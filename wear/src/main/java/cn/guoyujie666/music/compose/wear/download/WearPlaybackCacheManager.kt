package cn.guoyujie666.music.compose.wear.download

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheDataSource
import cn.guoyujie666.music.compose.core.player.AdjustablePlaybackCacheEvictor
import cn.guoyujie666.music.compose.core.player.playbackCacheLimitBytes
import cn.guoyujie666.music.compose.core.player.isPlaybackCacheComplete
import cn.guoyujie666.music.compose.core.setting.SettingsManager
import androidx.media3.datasource.cache.SimpleCache
import cn.guoyujie666.music.compose.core.player.streamHttpFactory
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.InterruptedIOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

internal fun formatStorageBytes(bytes: Long): String {
    val safe = bytes.coerceAtLeast(0L)
    return when {
        safe >= 1024L * 1024L * 1024L -> "%.2f GB".format(safe / (1024.0 * 1024.0 * 1024.0))
        safe >= 1024L * 1024L -> "%.1f MB".format(safe / (1024.0 * 1024.0))
        safe >= 1024L -> "%.0f KB".format(safe / 1024.0)
        else -> "$safe B"
    }
}

internal fun directorySizeBytes(dir: File): Long {
    if (!dir.exists()) return 0L
    if (dir.isFile) return dir.length()
    return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
}

/**
 * Manages Wear OS ExoPlayer [SimpleCache] for streaming audio playback caching.
 * Keeps cache under app cacheDir with watch-friendly default limit (250 MB) and
 * exposes safe size calculation and cache clearing.
 */
@OptIn(UnstableApi::class)
@Singleton
internal class WearPlaybackCacheManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settingsManager: SettingsManager,
) {
    private val prefs by lazy { context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }
    private val cacheDir by lazy { File(context.cacheDir, CACHE_DIR_NAME) }
    private val lock = Any()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var evictor: AdjustablePlaybackCacheEvictor? = null
    private var simpleCache: SimpleCache? = null
    private val _cacheLimitMb = MutableStateFlow(DEFAULT_LIMIT_MB)
    val cacheLimitFlow = _cacheLimitMb.asStateFlow()

    // The constructor is run by Hilt on the Activity/Service main thread.
    // Migration and the initial DataStore read must not hold up the first frame.
    private val initialLimit = scope.async {
        if (!prefs.getBoolean(KEY_MIGRATED, false)) {
            settingsManager.updatePlaybackCacheSize(prefs.getInt(KEY_LIMIT_MB, DEFAULT_LIMIT_MB))
            prefs.edit().putBoolean(KEY_MIGRATED, true).commit()
        }
        val limit = playbackCacheLimitBytes(settingsManager.getSettings().cacheSize, DEFAULT_LIMIT_MB)
        _cacheLimitMb.value = (limit / MEBIBYTE).toInt()
        limit
    }

    init {
        scope.launch {
            initialLimit.await()
            settingsManager.settingsFlow
                .map { playbackCacheLimitBytes(it.cacheSize, DEFAULT_LIMIT_MB) }
                .distinctUntilChanged()
                .collect { limit ->
                    synchronized(lock) {
                        val limitMb = (limit / MEBIBYTE).toInt()
                        // Leave an in-budget on-disk index lazy at launch. Enforce
                        // disabled/lower limits even if the previous process ended
                        // before its settings observer could evict the old files.
                        val needsDiskEviction = simpleCache == null && cacheDir.exists() &&
                            (limitMb == 0 || limitMb != cacheLimitMb() || directorySizeBytes(cacheDir) > limit)
                        if (simpleCache != null || needsDiskEviction) {
                            getOrCreateCache(limitMb)?.let { evictor?.resize(it, limit) }
                        }
                        _cacheLimitMb.value = limitMb
                    }
                }
        }
    }

    fun cacheLimitMb(): Int = _cacheLimitMb.value

    suspend fun setCacheLimitMb(limitMb: Int) {
        // A user change must not be overwritten by the legacy migration still in flight.
        initialLimit.await()
        settingsManager.updatePlaybackCacheSize(limitMb)
    }

    fun buildDataSourceFactory(): DataSource.Factory {
        val defaultUpstream = DefaultDataSource.Factory(context, streamHttpFactory(timeoutMs = 15_000))
        return DataSource.Factory {
            // Media3 can create factories/sources while constructing the player.
            // The blocking setup is postponed to open(), on its loader thread.
            DeferredWearDataSource {
                try {
                    runBlocking { initialLimit.await() }
                } catch (error: InterruptedException) {
                    // Loader cancellation is an I/O interruption, not a player crash.
                    throw InterruptedIOException("Cache setup interrupted").apply { initCause(error) }
                }
                synchronized(lock) {
                    val limitMb = cacheLimitMb()
                    val cache = if (limitMb == 0) null else getOrCreateCache(limitMb)
                    if (cache == null) {
                        defaultUpstream.createDataSource()
                    } else {
                        CacheDataSource.Factory()
                            .setCache(cache)
                            .setUpstreamDataSourceFactory(defaultUpstream)
                            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
                            .createDataSource()
                    }
                }
            }
        }
    }

    suspend fun isFullyCached(url: String): Boolean = withContext(Dispatchers.IO) {
        initialLimit.await()
        synchronized(lock) {
            val limit = cacheLimitMb()
            if (limit == 0 || !cacheDir.exists()) return@synchronized false
            val cache = getOrCreateCache(limit) ?: return@synchronized false
            isPlaybackCacheComplete(cache, url)
        }
    }

    suspend fun currentUsageBytes(): Long = withContext(Dispatchers.IO) {
        // Do not open SQLite/index just to display storage usage.
        synchronized(lock) {
            simpleCache?.cacheSpace ?: directorySizeBytes(cacheDir)
        }
    }

    suspend fun clearCache(): Long = withContext(Dispatchers.IO) {
        initialLimit.await()
        synchronized(lock) {
            // Clear using the real index whenever there is a cache, including
            // an on-disk cache that hasn't been opened yet in this process.
            val cache = simpleCache ?: if (cacheDir.exists()) getOrCreateCache(cacheLimitMb()) else null
            if (cache != null) {
                runCatching {
                    cache.keys.toList().forEach { key -> cache.removeResource(key) }
                }.onFailure { Log.w(TAG, "Failed clearing live SimpleCache", it) }
            }
            // An inaccessible/locked index may belong to another live owner.
            // Leave it intact and report remaining bytes rather than deleting its files.
            simpleCache?.cacheSpace ?: directorySizeBytes(cacheDir)
        }
    }

    private fun getOrCreateCache(limitMb: Int): SimpleCache? = synchronized(lock) {
        simpleCache?.let { return it }
        runCatching {
            cacheDir.mkdirs()
            val newEvictor = AdjustablePlaybackCacheEvictor(limitMb.toLong() * MEBIBYTE)
            SimpleCache(cacheDir, newEvictor, StandaloneDatabaseProvider(context)).also {
                simpleCache = it
                evictor = newEvictor
                newEvictor.resize(it, limitMb.toLong() * MEBIBYTE)
            }
        }.onFailure {
            Log.w(TAG, "Unable to initialize SimpleCache; falling back to uncached playback", it)
        }.getOrNull()
    }

    companion object {
        private const val TAG = "WearPlaybackCache"
        private const val PREFS_NAME = "wear_playback_cache_prefs"
        private const val KEY_LIMIT_MB = "cache_limit_mb"
        private const val KEY_MIGRATED = "cache_limit_migrated"
        private const val MEBIBYTE = 1024L * 1024L
        private const val CACHE_DIR_NAME = "wear_media_cache"
        internal const val DEFAULT_LIMIT_MB = 250
        internal val LIMIT_PRESETS_MB = listOf(0, 100, 250, 500, 1024)
    }
}

/** A source can be constructed on the UI thread; actual I/O begins at open(). */
@OptIn(UnstableApi::class)
internal class DeferredWearDataSource(private val create: () -> DataSource) : DataSource {
    private val listeners = mutableListOf<TransferListener>()
    private var delegate: DataSource? = null

    override fun addTransferListener(transferListener: TransferListener) {
        if (transferListener !in listeners) {
            listeners.add(transferListener)
            delegate?.addTransferListener(transferListener)
        }
    }

    override fun open(dataSpec: DataSpec): Long {
        check(delegate == null) { "DataSource must be closed before reopening" }
        val source = create().also { delegate = it }
        listeners.forEach(source::addTransferListener)
        return source.open(dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        checkNotNull(delegate).read(buffer, offset, length)

    override fun getUri(): Uri? = delegate?.uri
    override fun getResponseHeaders(): Map<String, List<String>> = delegate?.responseHeaders.orEmpty()

    override fun close() {
        try {
            delegate?.close()
        } finally {
            delegate = null
        }
    }
}
