package cn.guoyujie666.music.compose.wear.download

import android.content.Context
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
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
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val cacheDir = File(context.cacheDir, CACHE_DIR_NAME).apply { mkdirs() }
    private val lock = Any()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val initialLimitBytes = runBlocking(Dispatchers.IO) {
        // Before this version the wearable-specific preference controlled the
        // real cache, while the core setting was only a secondary copy.
        if (!prefs.getBoolean(KEY_MIGRATED, false)) {
            settingsManager.updatePlaybackCacheSize(prefs.getInt(KEY_LIMIT_MB, DEFAULT_LIMIT_MB))
            prefs.edit().putBoolean(KEY_MIGRATED, true).commit()
        }
        playbackCacheLimitBytes(settingsManager.getSettings().cacheSize, DEFAULT_LIMIT_MB)
    }
    private val evictor = AdjustablePlaybackCacheEvictor(initialLimitBytes)
    private var simpleCache: SimpleCache? = null
    private val _cacheLimitMb = MutableStateFlow((initialLimitBytes / MEBIBYTE).toInt())
    val cacheLimitFlow = _cacheLimitMb.asStateFlow()

    init {
        scope.launch {
            settingsManager.settingsFlow
                .map { playbackCacheLimitBytes(it.cacheSize, DEFAULT_LIMIT_MB) }
                .distinctUntilChanged()
                .collect { limit ->
                    synchronized(lock) {
                        // Initialize existing on-disk entries even when caching
                        // is disabled, to enforce a newly selected zero limit.
                        getOrCreateCache((limit / MEBIBYTE).toInt())?.let { evictor.resize(it, limit) }
                        _cacheLimitMb.value = (limit / MEBIBYTE).toInt()
                    }
                }
        }
    }

    fun cacheLimitMb(): Int = _cacheLimitMb.value

    suspend fun setCacheLimitMb(limitMb: Int) {
        settingsManager.updatePlaybackCacheSize(limitMb)
    }

    fun buildDataSourceFactory(): DataSource.Factory {
        val defaultUpstream = DefaultDataSource.Factory(context, streamHttpFactory(timeoutMs = 15_000))
        // The service holds this factory for its entire lifetime. Decide on
        // caching for each new data source, not just when the service starts.
        return DataSource.Factory {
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

    suspend fun isFullyCached(url: String): Boolean = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val cache = simpleCache ?: return@synchronized false
            isPlaybackCacheComplete(cache, url)
        }
    }

    suspend fun currentUsageBytes(): Long = withContext(Dispatchers.IO) {
        synchronized(lock) {
            simpleCache?.cacheSpace ?: directorySizeBytes(cacheDir)
        }
    }

    suspend fun clearCache(): Long = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val cache = simpleCache
            if (cache != null) {
                runCatching {
                    cache.keys.toList().forEach { key -> cache.removeResource(key) }
                }.onFailure { Log.w(TAG, "Failed clearing live SimpleCache", it) }
            } else {
                runCatching {
                    cacheDir.listFiles()?.forEach { it.deleteRecursively() }
                }.onFailure { Log.w(TAG, "Failed deleting cacheDir", it) }
            }
            simpleCache?.cacheSpace ?: directorySizeBytes(cacheDir)
        }
    }

    private fun getOrCreateCache(limitMb: Int): SimpleCache? = synchronized(lock) {
        simpleCache?.let { return it }
        runCatching {
            cacheDir.mkdirs()
            SimpleCache(cacheDir, evictor, StandaloneDatabaseProvider(context)).also {
                simpleCache = it
                evictor.resize(it, limitMb.toLong() * MEBIBYTE)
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
