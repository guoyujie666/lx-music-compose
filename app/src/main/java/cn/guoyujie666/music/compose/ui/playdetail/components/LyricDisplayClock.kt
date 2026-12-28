package cn.guoyujie666.music.compose.ui.playdetail.components

import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Vsync-driven display clock. The player is authoritative, but its currentPosition
 * may be quantized by the decoder/output sink. A duplicate sample is not a new
 * time anchor. Interpolate between real updates and slew small phase errors,
 * never allowing the highlight to run unbounded while the source is stalled.
 *
 * One instance per visible, playing word-timed session. The caller recreates it
 * on an explicit seek, track change, visibility change, or preview release.
 */
internal class LyricDisplayClock {
    private var lastFrameNanos: Long? = null
    private var lastSampleNanos: Long? = null
    private var lastSamplePosition: Long = 0L
    private var speed = 0f
    private var position = 0.0
    private var pendingCorrection = 0.0

    fun shouldSample(frameNanos: Long, playbackSpeed: Float): Boolean {
        val previousSample = lastSampleNanos
        return previousSample == null || playbackSpeed != speed ||
            frameNanos - previousSample >= SAMPLE_INTERVAL_NS
    }

    fun advance(frameNanos: Long, playbackSpeed: Float, authoritativePosition: Long? = null): Long {
        val newSpeed = playbackSpeed.takeIf { it.isFinite() && it > 0f } ?: 0f
        val previousFrame = lastFrameNanos
        val oldSpeed = speed
        val sample = authoritativePosition?.coerceAtLeast(0L)
        val initial = previousFrame == null
        val resume = oldSpeed == 0f && newSpeed > 0f
        val pause = newSpeed == 0f
        lastFrameNanos = frameNanos
        speed = newSpeed
        if (initial || resume || pause) {
            if (sample != null) {
                position = sample.toDouble()
                lastSamplePosition = sample
                lastSampleNanos = frameNanos
            }
            pendingCorrection = 0.0
            return position.roundToLong()
        }

        val deltaMs = (frameNanos - previousFrame).coerceAtLeast(0L) / 1_000_000.0
        // Account for elapsed vsync time, not the number of delivered frames.
        val elapsed = deltaMs * oldSpeed
        val correction = pendingCorrection.coerceIn(-elapsed * SLEW_FRACTION, elapsed * SLEW_FRACTION)
        val previousPosition = position
        position += elapsed + correction
        pendingCorrection -= correction
        if (sample != null) {
            lastSampleNanos = frameNanos
            if (sample != lastSamplePosition) {
                val error = sample - position
                val discontinuity = abs(error) >= DISCONTINUITY_MS
                if (discontinuity) {
                    // Explicit seekRevision normally recreates this clock. This also
                    // covers a backend discontinuity without an explicit UI seek.
                    position = sample.toDouble()
                    pendingCorrection = 0.0
                } else {
                    // Do not chase a repeated (quantized) timestamp or reset the
                    // drawing position at every decoder update.
                    pendingCorrection = if (abs(error) < DEADBAND_MS) 0.0
                        else error.coerceIn(-MAX_CORRECTION_MS, MAX_CORRECTION_MS)
                }
                lastSamplePosition = sample
                if (discontinuity) return position.roundToLong()
            }
        }
        val maxLead = MAX_LEAD_MS * newSpeed
        position = position.coerceAtMost(lastSamplePosition + maxLead)
            .coerceAtLeast(previousPosition)
        return position.roundToLong()
    }

    companion object {
        private const val SAMPLE_INTERVAL_NS = 80_000_000L
        // Offloaded FLAC positions may be delivered only about once a second.
        private const val MAX_LEAD_MS = 1_250.0
        private const val MAX_CORRECTION_MS = 120.0
        private const val DISCONTINUITY_MS = 500.0
        private const val DEADBAND_MS = 24.0
        private const val SLEW_FRACTION = 0.18
    }
}
