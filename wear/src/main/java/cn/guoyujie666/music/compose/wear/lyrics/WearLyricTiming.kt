package cn.guoyujie666.music.compose.wear.lyrics

import cn.guoyujie666.music.compose.core.lyric.LyricHighlightTiming
import cn.guoyujie666.music.compose.core.lyric.LyricWord
import cn.guoyujie666.music.compose.core.model.LyricWordHighlightStyles
import cn.guoyujie666.music.compose.wear.sync.REMOTE_POLL_MS

/** One coarse playback sample. A live Media3 position wins even if frozen or seeking backwards. */
internal class WearLyricAnchor(
    val positionMs: Long,
    private val sampleTimeMs: Long,
    private val speed: Float,
    private val durationMs: Long,
    private val remote: Boolean = false,
) {
    fun positionAt(nowMs: Long, playerPositionMs: Long?): Long {
        // Phone snapshots arrive every two seconds. Bound drift if the connection stalls.
        val elapsed = (nowMs - sampleTimeMs).coerceIn(0L, if (remote) REMOTE_POLL_MS + 500L else 500L)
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
    Clear(0f, 1f), Neighbor(2.4f, 0.56f), Near(4.2f, 0.34f), Distant(6.0f, 0.20f),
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

/**
 * Exact signed vertical scroll delta (in px) to center a LazyColumn item in the viewport.
 * Works identically for any contentPadding because LazyListLayoutInfo reports viewportStartOffset
 * and viewportEndOffset in the same coordinate space as LazyListItemInfo.offset.
 */
internal fun lyricLazyCenterDelta(
    itemOffset: Int,
    itemSize: Int,
    viewportStartOffset: Int,
    viewportEndOffset: Int,
): Float {
    val viewportCenter = (viewportStartOffset + viewportEndOffset) / 2f
    val itemCenter = itemOffset + itemSize / 2f
    return itemCenter - viewportCenter
}

internal data class LyricSpringStep(
    val stepPx: Float,
    val nextVelocityPxPerSec: Float,
)

/**
 * Analytical critically-damped spring integration (zeta = 1.0) for silky, overshoot-free lyric
 * centering with continuous velocity even when lines advance rapidly mid-scroll.
 */
internal fun lyricSpringTrackStep(
    deltaPx: Float,
    velocityPxPerSec: Float,
    dtSec: Float,
    omega: Float,
): LyricSpringStep {
    val dt = dtSec.coerceIn(0.001f, 0.032f)
    val w = omega.coerceAtLeast(0.5f)
    val x0 = -deltaPx
    val c1 = x0
    val c2 = velocityPxPerSec + w * c1
    val decay = kotlin.math.exp((-w * dt).toDouble()).toFloat()
    val linear = c1 + c2 * dt
    val xNext = linear * decay
    val vNext = (c2 - w * linear) * decay
    val step = xNext - x0
    return LyricSpringStep(stepPx = step, nextVelocityPxPerSec = vNext)
}

/**
 * Target contextual opacity for a lyric line with smooth focus falloff.
 * While the user is manually browsing, surrounding lines gently brighten so picking a line is effortless.
 */
internal fun lyricLineTargetAlpha(index: Int, active: Int, isTimed: Boolean, browsing: Boolean): Float {
    if (!isTimed || active < 0) return 1f
    if (browsing) return if (index == active) 1f else 0.84f
    return when (kotlin.math.abs(index - active)) {
        0 -> 1f
        1 -> 0.56f
        2 -> 0.34f
        else -> 0.20f
    }
}

/**
 * Target contextual scale for a lyric line, providing clear visual hierarchy around the active line.
 */
internal fun lyricLineTargetScale(index: Int, active: Int, isTimed: Boolean, browsing: Boolean): Float {
    if (!isTimed || active < 0) return 1f
    if (browsing) return if (index == active) 1.02f else 0.97f
    return when (kotlin.math.abs(index - active)) {
        0 -> 1.04f
        1 -> 0.95f
        2 -> 0.91f
        else -> 0.88f
    }
}

/**
 * Adaptive smooth auto-scroll duration in ms:
 * - Normal line transitions glide calmly (520–780ms) instead of snapping harshly, letting the new line
 *   begin its highlight immediately and drift smoothly toward the center.
 * - Returning after user browsing uses an even gentler ease (660–900ms).
 */
internal fun lyricAutoScrollDurationMs(
    distancePx: Float,
    viewportHeightPx: Int,
    returningFromBrowse: Boolean,
): Int {
    val absDist = kotlin.math.abs(distancePx)
    val span = viewportHeightPx.coerceAtLeast(160).toFloat()
    val ratio = (absDist / span).coerceIn(0f, 1.5f)
    return if (returningFromBrowse) {
        (660f + ratio * 160f).toInt().coerceIn(660, 900)
    } else {
        (520f + ratio * 180f).toInt().coerceIn(520, 780)
    }
}

/**
 * Only auto-return from manual browsing when actively playing and the user has stopped scrolling.
 * When paused, never snap back so the user can freely scroll and select any lyric line.
 */
internal fun shouldAutoReturnFromBrowse(
    browsing: Boolean,
    isPlaying: Boolean,
    isUserScrolling: Boolean,
): Boolean = browsing && isPlaying && !isUserScrolling
