package cn.guoyujie666.music.compose.wear.lyrics

import cn.guoyujie666.music.compose.core.lyric.LyricHighlightTiming
import cn.guoyujie666.music.compose.core.lyric.LyricWord

/** One coarse playback sample. A live Media3 position wins even if frozen or seeking backwards. */
internal class WearLyricAnchor(
    val positionMs: Long,
    private val sampleTimeMs: Long,
    private val speed: Float,
    private val durationMs: Long,
) {
    fun positionAt(nowMs: Long, playerPositionMs: Long?): Long {
        // Don't extrapolate through a stalled connection beyond one WearPlayerConnection tick.
        val elapsed = (nowMs - sampleTimeMs).coerceIn(0L, 500L)
        val position = playerPositionMs ?: (positionMs + (elapsed * speed).toLong())
        return if (durationMs > 0L) position.coerceIn(0L, durationMs) else position.coerceAtLeast(0L)
    }
}

internal fun LyricWord.wearFadeAt(positionMs: Long, lineStartMs: Long): Float =
    LyricHighlightTiming.fadeFractionAt(positionMs - lineStartMs, startTime, duration)
