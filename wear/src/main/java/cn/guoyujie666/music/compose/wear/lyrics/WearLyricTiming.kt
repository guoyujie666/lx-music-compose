package cn.guoyujie666.music.compose.wear.lyrics

import cn.guoyujie666.music.compose.core.lyric.LyricHighlightTiming
import cn.guoyujie666.music.compose.core.lyric.LyricWord
import cn.guoyujie666.music.compose.core.model.LyricWordHighlightStyles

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

internal fun LyricWord.highlightAt(positionMs: Long, lineStartMs: Long, style: String): Float =
    if (style == LyricWordHighlightStyles.SWEEP) {
        LyricHighlightTiming.fractionAt(positionMs - lineStartMs, startTime, duration)
    } else wearFadeAt(positionMs, lineStartMs)

internal enum class WearLyricFocus(val blurDp: Float, val opacity: Float) {
    Clear(0f, 1f), Neighbor(0.55f, 0.94f), Near(1.35f, 0.84f), Distant(2.9f, 0.71f),
}

internal fun lyricFocus(index: Int, active: Int, enabled: Boolean, browsing: Boolean): WearLyricFocus {
    if (!enabled || browsing || active < 0) return WearLyricFocus.Clear
    return when (kotlin.math.abs(index - active)) {
        0 -> WearLyricFocus.Clear
        1 -> WearLyricFocus.Neighbor
        2, 3 -> WearLyricFocus.Near
        else -> WearLyricFocus.Distant
    }
}

internal fun lyricCenterDelta(top: Int, height: Int, viewport: Int): Float =
    top + (height - viewport) / 2f
