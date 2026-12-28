package cn.guoyujie666.music.compose.core.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheEvictor
import androidx.media3.datasource.cache.CacheSpan
import java.util.TreeSet

/** The UI's MB denotes 1024 * 1024 bytes, on both phone and watch. */
fun playbackCacheLimitBytes(value: String, defaultMb: Int = 500): Long =
    (value.toLongOrNull() ?: defaultMb.toLong()).coerceIn(0L, 2048L) * 1024L * 1024L

/**
 * Capacity changes use the same SimpleCache instance as all live data sources.
 *
 * SimpleCache serializes its callbacks on its own monitor. Resize uses that same
 * monitor, so there is no separate eviction lock or race with a committing span.
 */
@OptIn(UnstableApi::class)
class AdjustablePlaybackCacheEvictor(initialLimitBytes: Long) : CacheEvictor {
    @Volatile
    var limitBytes: Long = initialLimitBytes.coerceAtLeast(0L)
        private set

    private val spans = TreeSet<CacheSpan>(compareBy<CacheSpan> { it.lastTouchTimestamp }
        .thenComparator { first, second -> first.compareTo(second) })
    private var bytes = 0L

    fun resize(cache: Cache, limitBytes: Long) = synchronized(cache) {
        this.limitBytes = limitBytes.coerceAtLeast(0L)
        evict(cache, 0L)
    }

    override fun requiresCacheSpanTouches(): Boolean = true

    override fun onCacheInitialized() = Unit

    override fun onStartFile(cache: Cache, key: String, position: Long, length: Long) {
        if (length != C.LENGTH_UNSET.toLong()) evict(cache, length)
    }

    override fun onSpanAdded(cache: Cache, span: CacheSpan) {
        if (spans.add(span)) bytes += span.length
        // Unknown-length upstream data and an in-flight write during a resize
        // are accounted for as soon as Media3 commits the corresponding file.
        evict(cache, 0L)
    }

    override fun onSpanRemoved(cache: Cache, span: CacheSpan) {
        if (spans.remove(span)) bytes -= span.length
    }

    override fun onSpanTouched(cache: Cache, oldSpan: CacheSpan, newSpan: CacheSpan) {
        onSpanRemoved(cache, oldSpan)
        onSpanAdded(cache, newSpan)
    }

    private fun evict(cache: Cache, requestedBytes: Long) {
        val availableForExistingSpans = (limitBytes - requestedBytes.coerceAtLeast(0L)).coerceAtLeast(0L)
        while (bytes > availableForExistingSpans && spans.isNotEmpty()) {
            val oldest = spans.first()
            cache.removeSpan(oldest)
            // Media3 invokes onSpanRemoved synchronously. If a stale span was
            // externally removed, avoid looping forever on an unchanged entry.
            if (spans.remove(oldest)) bytes -= oldest.length
        }
    }
}
