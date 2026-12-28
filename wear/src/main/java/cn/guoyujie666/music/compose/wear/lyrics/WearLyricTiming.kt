package cn.guoyujie666.music.compose.wear.lyrics

import cn.guoyujie666.music.compose.core.lyric.LyricHighlightTiming
import cn.guoyujie666.music.compose.core.lyric.LyricWord
import cn.guoyujie666.music.compose.core.model.LyricWordHighlightStyles
import cn.guoyujie666.music.compose.wear.sync.REMOTE_POLL_MS
import kotlin.math.abs
import kotlin.math.roundToLong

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

/**
 * Local MediaController position is periodically re-anchored by Media3/output sink
 * and may repeat or regress slightly (especially with audio offload). Keep a
 * monotonic display clock while advancing; only a real discontinuity resets it.
 * Small phase error is corrected gradually and extrapolation has a bounded lead.
 * Remote phone control continues using WearLyricAnchor instead.
 */
internal class WearLyricDisplayClock {
    private var previousFrame: Long? = null
    private var previousSample: Long? = null
    private var lastAuthoritativePosition = 0L
    private var speed = 0f
    private var position = 0.0
    private var pendingCorrection = 0.0

    fun shouldSample(nowNanos: Long, playbackSpeed: Float): Boolean {
        val last = previousSample
        return last == null || playbackSpeed != speed || nowNanos - last >= SAMPLE_INTERVAL_NS
    }

    fun advance(
        nowNanos: Long, playbackSpeed: Float, authoritativePosition: Long? = null,
        interpolate: Boolean = true,
    ): Long {
        val newSpeed = playbackSpeed.takeIf { it.isFinite() && it > 0f } ?: 0f
        val lastFrame = previousFrame
        val oldSpeed = speed
        val sample = authoritativePosition?.coerceAtLeast(0L)
        previousFrame = nowNanos
        speed = newSpeed

        if (lastFrame == null || oldSpeed == 0f || newSpeed == 0f) {
            // Pauses, buffer transitions and resumed/seek sessions use the actual clock.
            if (sample != null) {
                position = sample.toDouble()
                lastAuthoritativePosition = sample
                previousSample = nowNanos
            }
            pendingCorrection = 0.0
            return position.roundToLong()
        }

        if (!interpolate) {
            // Plain line lyrics need only the authoritative line boundary. Keep
            // it monotonic, without intentionally predicting ahead of playback.
            if (sample != null) {
                previousSample = nowNanos
                lastAuthoritativePosition = maxOf(lastAuthoritativePosition, sample)
            }
            position = maxOf(position, lastAuthoritativePosition.toDouble())
            pendingCorrection = 0.0
            return position.roundToLong()
        }

        val elapsed = (nowNanos - lastFrame).coerceAtLeast(0L) / 1_000_000.0 * oldSpeed
        val oldPosition = position
        val correction = pendingCorrection.coerceIn(-elapsed * SLEW_FRACTION, elapsed * SLEW_FRACTION)
        position += elapsed + correction
        pendingCorrection -= correction

        if (sample != null) {
            previousSample = nowNanos
            // MediaController discontinuity callbacks recreate this clock on seeks,
            // repeat transitions and timeline corrections. Repeated/stale samples are
            // not new anchors; never jerk backwards merely because the sink lags.
            if (sample > lastAuthoritativePosition) {
                val error = sample - position
                lastAuthoritativePosition = sample
                if (error >= HARD_FORWARD_MS) {
                    position = sample.toDouble()
                    pendingCorrection = 0.0
                } else {
                    pendingCorrection = if (abs(error) < DEADBAND_MS) 0.0
                        else error.coerceIn(-MAX_CORRECTION_MS, MAX_CORRECTION_MS)
                }
            }
        }

        // A quantized offloaded sink can report unchanged position for about one
        // second. Allow a finite interpolation window, then freeze if it stalls.
        // Never decrease an already displayed position even when speed decreases.
        position = position.coerceAtMost(lastAuthoritativePosition + MAX_LEAD_MS * newSpeed)
            .coerceAtLeast(oldPosition)
        return position.roundToLong()
    }

    private companion object {
        const val SAMPLE_INTERVAL_NS = 80_000_000L
        const val MAX_LEAD_MS = 1_250.0
        const val HARD_FORWARD_MS = 500.0
        const val DEADBAND_MS = 24.0
        const val MAX_CORRECTION_MS = 120.0
        const val SLEW_FRACTION = 0.18
    }
}

internal fun LyricWord.wearFadeAt(positionMs: Long, lineStartMs: Long): Float =
    LyricHighlightTiming.fadeFractionAt(positionMs - lineStartMs, startTime, duration)

internal fun LyricWord.highlightAt(
    positionMs: Long, lineStartMs: Long, style: String, nextLineStartMs: Long? = null,
): Float {
    val sweep = style == LyricWordHighlightStyles.SWEEP
    val relativeBoundary = nextLineStartMs?.let { (it - lineStartMs).coerceAtLeast(0L) }
    // Keep the working FADE timing untouched. Only the spatial sweep needs a
    // visible completion frame before lineIndexAt advances to the next row.
    val onset = if (sweep) {
        LyricHighlightTiming.renderStartBeforeLineBoundary(startTime, lineStartMs, nextLineStartMs)
    } else relativeBoundary?.let { startTime.coerceAtMost(it) } ?: startTime
    val effectiveDuration = if (sweep) {
        LyricHighlightTiming.sweepDurationBeforeLineBoundary(startTime, duration, lineStartMs, nextLineStartMs)
    } else {
        LyricHighlightTiming.fadeDurationBeforeLineBoundary(startTime, duration, lineStartMs, nextLineStartMs)
    }
    return LyricHighlightTiming.fractionAt(positionMs - lineStartMs, onset, effectiveDuration)
}

internal enum class WearLyricFocus(val blurDp: Float, val opacity: Float) {
    Clear(0f, 1f), Neighbor(1f, 0.94f), Near(2.25f, 0.84f), Distant(4.25f, 0.71f),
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
 * The fully lit boundary must track the real sweep progress. Feather only into
 * the unspoken side (not backward into sung glyphs), shrinking at both ends.
 */
internal fun sweepFeatherWidth(progressPx: Float, widthPx: Float, maxWidthPx: Float): Float =
    minOf(maxWidthPx, progressPx, widthPx - progressPx).coerceAtLeast(0f)
