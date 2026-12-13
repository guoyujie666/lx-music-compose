package cn.guoyujie666.music.compose.wear.download

import android.content.Context
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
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
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val cacheDir = File(context.cacheDir, CACHE_DIR_NAME).apply { mkdirs() }
    private val lock = Any()
    @Volatile private var simpleCache: SimpleCache? = null

    fun cacheLimitMb(): Int = prefs.getInt(KEY_LIMIT_MB, DEFAULT_LIMIT_MB).coerceAtLeast(0)

    fun setCacheLimitMb(limitMb: Int) {
        val clamped = limitMb.coerceIn(0, 2048)
        prefs.edit().putInt(KEY_LIMIT_MB, clamped).apply()
        synchronized(lock) {
            releaseCacheLocked()
        }
    }

    fun buildDataSourceFactory(): DataSource.Factory {
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent("Mozilla/5.0 (Windows NT 10.0; WOW64) AppleWebKit/537.36")
            .setDefaultRequestProperties(mapOf(
                "Accept" to "audio/*, application/octet-stream, */*",
                "Accept-Encoding" to "identity",
            ))
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(15_000)
            .setAllowCrossProtocolRedirects(true)
        val defaultUpstream = DefaultDataSource.Factory(context, httpFactory)
        val limitMb = cacheLimitMb()
        if (limitMb <= 0) return defaultUpstream
        val cache = getOrCreateCache(limitMb) ?: return defaultUpstream
        return CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(defaultUpstream)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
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
            val evictor = LeastRecentlyUsedCacheEvictor(limitMb.toLong() * 1024L * 1024L)
            SimpleCache(cacheDir, evictor, StandaloneDatabaseProvider(context)).also {
                simpleCache = it
            }
        }.onFailure {
            Log.w(TAG, "Unable to initialize SimpleCache; falling back to uncached playback", it)
        }.getOrNull()
    }

    private fun releaseCacheLocked() {
        runCatching { simpleCache?.release() }
        simpleCache = null
    }

    companion object {
        private const val TAG = "WearPlaybackCache"
        private const val PREFS_NAME = "wear_playback_cache_prefs"
        private const val KEY_LIMIT_MB = "cache_limit_mb"
        private const val CACHE_DIR_NAME = "wear_media_cache"
        internal const val DEFAULT_LIMIT_MB = 250
        internal val LIMIT_PRESETS_MB = listOf(0, 100, 250, 500, 1024)
    }
}
