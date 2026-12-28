package cn.guoyujie666.music.compose.ui.playdetail.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricDisplayClockTest {
    private fun Long.ns() = this * 1_000_000L

    @Test fun quantizedOneSecondDecoderPositionStaysContinuousOnVsync() {
        for (quantum in listOf(250L, 1000L)) {
            val clock = LyricDisplayClock()
            var previous = 0L
            var samples = 0
            for (frameMs in 0L..6000L step 16L) {
                val frame = frameMs.ns()
                val sample = if (clock.shouldSample(frame, 1f)) {
                    samples++
                    frameMs / quantum * quantum
                } else null
                val position = clock.advance(frame, 1f, sample)
                if (frameMs > 0L) assertTrue("quantum=$quantum frame=$frameMs previous=$previous value=$position", position - previous in 10L..22L)
                assertTrue(kotlin.math.abs(position - frameMs) <= 140L)
                previous = position
            }
            assertTrue(samples < 90)
        }
    }

    @Test fun actualPlaybackRateAndDroppedFramesChangeMediaTime() {
        val clock = LyricDisplayClock()
        assertEquals(1_000L, clock.advance(0L, 2f, 1000L))
        assertEquals(1_032L, clock.advance(16L.ns(), 2f))
        assertEquals(1_200L, clock.advance(100L.ns(), 2f, 1200L))
        assertEquals(1_232L, clock.advance(116L.ns(), 0.5f, 1232L))
        assertEquals(1_240L, clock.advance(132L.ns(), 0.5f))
    }

    @Test fun bufferingOrPauseImmediatelyStopsAtAuthoritativePositionAndResumesWithoutCatchup() {
        val clock = LyricDisplayClock()
        clock.advance(0L, 1f, 1000L)
        assertEquals(1032L, clock.advance(32L.ns(), 1f))
        assertTrue(clock.shouldSample(48L.ns(), 0f))
        assertEquals(1010L, clock.advance(48L.ns(), 0f, 1010L))
        assertEquals(1010L, clock.advance(1000L.ns(), 0f, 1010L))
        assertEquals(1010L, clock.advance(2000L.ns(), 1f, 1010L))
        assertEquals(1026L, clock.advance(2016L.ns(), 1f))
    }

    @Test fun unchangedPlayerPositionCapsPredictionAndLargeDiscontinuityResets() {
        val clock = LyricDisplayClock()
        clock.advance(0L, 1f, 10_000L)
        for (frameMs in 16L..4_000L step 16L) {
            val frame = frameMs.ns()
            val sample = if (clock.shouldSample(frame, 1f)) 10_000L else null
            assertTrue(clock.advance(frame, 1f, sample) <= 11_250L)
        }
        assertEquals(11_250L, clock.advance(4016L.ns(), 1f, 10_000L))
        assertEquals(6_000L, clock.advance(4032L.ns(), 1f, 6000L))
        assertEquals(6016L, clock.advance(4048L.ns(), 1f))
        assertEquals(30_000L, clock.advance(4064L.ns(), 1f, 30_000L))
    }

    @Test fun replacingClockOnExplicitSeekAcceptsBothDirectionsAndNewTracks() {
        val first = LyricDisplayClock()
        assertEquals(100_000L, first.advance(0L, 1f, 100_000L))
        assertEquals(2_000L, LyricDisplayClock().advance(16L.ns(), 1f, 2000L))
        assertEquals(150_000L, LyricDisplayClock().advance(32L.ns(), 1f, 150_000L))
        assertEquals(0L, LyricDisplayClock().advance(48L.ns(), 1f, 0L))
    }
}
