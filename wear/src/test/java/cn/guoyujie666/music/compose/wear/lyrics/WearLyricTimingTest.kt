package cn.guoyujie666.music.compose.wear.lyrics

import cn.guoyujie666.music.compose.core.lyric.LyricWord
import cn.guoyujie666.music.compose.core.model.LyricWordHighlightStyles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WearLyricTimingTest {
    @Test fun localDisplayClockInterpolatesQuantizedSamplesWithoutMovingBackward() {
        val clock = WearLyricDisplayClock()
        var last = 0L
        for (ms in 0L..4000L step 16L) {
            val raw = (ms / 1000L) * 1000L
            val now = ms * 1_000_000L
            val sample = raw.takeIf { clock.shouldSample(now, 1f) }
            val displayed = clock.advance(now, 1f, sample)
            assertTrue("At $ms ms, lyric position must not regress", displayed >= last)
            assertTrue("At $ms ms, interpolation should advance near real time",
                kotlin.math.abs(displayed - ms) <= 200L)
            last = displayed
        }
    }

    @Test fun plainLineLyricsStayAuthoritativeAndMonotonicWithoutPredictingAhead() {
        val clock = WearLyricDisplayClock()
        assertEquals(20_000L, clock.advance(0L, 1f, 20_000L, interpolate = false))
        assertEquals(20_000L, clock.advance(1_000_000_000L, 1f, 19_950L, interpolate = false))
        assertEquals(21_000L, clock.advance(2_000_000_000L, 1f, 21_000L, interpolate = false))
    }

    @Test fun localDisplayClockIgnoresSmallBackwardSamplesAndBoundsAnActualStall() {
        val clock = WearLyricDisplayClock()
        assertEquals(1000L, clock.advance(0L, 1f, 1000L))
        assertEquals(1080L, clock.advance(80_000_000L, 1f, 990L))
        assertEquals(1160L, clock.advance(160_000_000L, 1f, 1000L))
        val stalled = clock.advance(5_000_000_000L, 1f, 1000L)
        assertEquals(2250L, stalled)
        assertEquals(stalled, clock.advance(6_000_000_000L, 1f, 1000L))
        // A legitimate advance catches up without ever snapping backwards.
        assertTrue(clock.advance(6_080_000_000L, 1f, 2000L) >= stalled)
    }

    @Test fun localClockUsesActualSpeedPausesAndReseedsAfterSeekOrRepeat() {
        val clock = WearLyricDisplayClock()
        assertEquals(5000L, clock.advance(0L, 2f, 5000L))
        assertEquals(5200L, clock.advance(100_000_000L, 2f))
        assertEquals(5150L, clock.advance(200_000_000L, 0f, 5150L))
        assertEquals(5150L, clock.advance(300_000_000L, 0f))
        assertEquals(5150L, clock.advance(400_000_000L, 0.5f, 5150L))
        assertEquals(5200L, clock.advance(500_000_000L, 0.5f))
        // The UI recreates this clock on discontinuity/queue identity.
        assertEquals(100L, WearLyricDisplayClock().advance(0L, 1f, 100L))
    }

    @Test fun overlappingLastWordFinishesAtNextLineWithEitherOffsetSign() {
        val last = LyricWord("last", startTime = 800L, duration = 600L)
        for (offset in listOf(-350L, 0L, 350L)) {
            val start = 5000L + offset
            val next = 6000L + offset
            assertEquals(0f, last.highlightAt(start + 799L, start, LyricWordHighlightStyles.SWEEP, next), 0f)
            assertEquals(2f / 3f, last.highlightAt(start + 900L, start, LyricWordHighlightStyles.SWEEP, next), 0.0001f)
            assertEquals(1f, last.highlightAt(next - 50L, start, LyricWordHighlightStyles.SWEEP, next), 0f)
            assertEquals(1f, last.highlightAt(next, start, LyricWordHighlightStyles.SWEEP, next), 0f)
            assertEquals(1f / 3f, last.highlightAt(next, start, LyricWordHighlightStyles.SWEEP), 0.0001f)
        }
    }

    @Test fun sweepCompletesOnAnActualActiveFrameAt20_60_120Hz() {
        val row = 5_000L
        val next = 6_000L
        for (hz in listOf(20, 60, 120)) {
            // Include all integer frame phases at each display cadence.
            for (phase in 0 until (1000 + hz - 1) / hz) {
                for (word in listOf(LyricWord("long", 800L, 600L),
                    LyricWord("late", 970L, 300L), LyricWord("malformed", 1_100L, 300L))) {
                    var completedFrame = false
                    var frame = 0
                    while (true) {
                        val position = row + phase + frame * 1_000L / hz
                        if (position >= next) break
                        if (word.highlightAt(position, row, LyricWordHighlightStyles.SWEEP, next) == 1f) {
                            completedFrame = true
                        }
                        frame++
                    }
                    assertTrue("No lit final frame for ${word.text}, ${hz}Hz, phase=${phase}ms", completedFrame)
                }
            }
        }
    }

    @Test fun sweepWordsAlreadyFinishingEarlyKeepOriginalTiming() {
        val word = LyricWord("first", 100L, 200L)
        for (position in listOf(1090L, 1100L, 1200L, 1300L, 1900L)) {
            assertEquals(word.highlightAt(position, 1000L, LyricWordHighlightStyles.SWEEP),
                word.highlightAt(position, 1000L, LyricWordHighlightStyles.SWEEP, 2000L), 0f)
        }
    }

    @Test fun minimumFadeDurationDoesNotCrossNextLine() {
        val word = LyricWord("end", 950L, 30L)
        assertEquals(0.5f, word.highlightAt(1975L, 1000L, LyricWordHighlightStyles.FADE, 2000L), 0f)
        assertEquals(1f, word.highlightAt(2000L, 1000L, LyricWordHighlightStyles.FADE, 2000L), 0f)
    }

    @Test fun featherLeadsTrueFrontAndNarrowsAtWrappedFragmentBoundaries() {
        assertEquals(0f, sweepFeatherWidth(0f, 40f, 8f), 0f)
        assertEquals(1f, sweepFeatherWidth(1f, 40f, 8f), 0f)
        assertEquals(8f, sweepFeatherWidth(20f, 40f, 8f), 0f)
        assertEquals(1f, sweepFeatherWidth(39f, 40f, 8f), 0f)
        assertEquals(0f, sweepFeatherWidth(40f, 40f, 8f), 0f)
        assertEquals(1f, sweepFeatherWidth(1f, 2f, 8f), 0f)
    }

    @Test fun sweepUsesWholeWordDurationWhileFadeMatchesPhoneCap() {
        val word = LyricWord("long", startTime = 200L, duration = 2_000L)
        assertEquals(1f, word.highlightAt(1700, 1000, LyricWordHighlightStyles.FADE), 0f)
        assertEquals(0.25f, word.highlightAt(1700, 1000, LyricWordHighlightStyles.SWEEP), 0f)
        assertEquals(0f, word.highlightAt(1000, 1000, LyricWordHighlightStyles.SWEEP), 0f)
        assertEquals(1f, word.highlightAt(3200, 1000, LyricWordHighlightStyles.SWEEP), 0f)
    }

    @Test fun focusIsSymmetricAndDisabledWhenReadingOrUntimed() {
        assertEquals(WearLyricFocus.Clear, lyricFocus(4, 4, true, false))
        assertEquals(WearLyricFocus.Neighbor, lyricFocus(3, 4, true, false))
        assertEquals(lyricFocus(1, 4, true, false), lyricFocus(7, 4, true, false))
        assertEquals(WearLyricFocus.Distant, lyricFocus(8, 4, true, false))
        assertEquals(WearLyricFocus.Clear, lyricFocus(8, 4, true, true))
        assertEquals(WearLyricFocus.Clear, lyricFocus(8, 4, false, false))
        assertEquals(WearLyricFocus.Clear, lyricFocus(8, -1, true, false))
    }

    @Test fun centerUsesMeasuredHeightForWrappedLyricsAndBothScrollDirections() {
        assertEquals(0f, lyricCenterDelta(70, 60, 200), 0f)
        assertEquals(30f, lyricCenterDelta(120, 20, 200), 0f)
        assertEquals(-55f, lyricCenterDelta(15, 60, 200), 0f)
    }

    @Test fun livePositionWinsDuringBufferingAndBothSeekDirections() {
        val sample = WearLyricAnchor(5_000L, 100L, 2f, 20_000L)
        assertEquals(5_000L, sample.positionAt(400L, 5_000L))
        assertEquals(5_000L, sample.positionAt(600L, 5_000L))
        assertEquals(800L, sample.positionAt(610L, 800L))
        assertEquals(12_345L, sample.positionAt(620L, 12_345L))
    }

    @Test fun fallbackUsesPlaybackSpeedButNeverRunsPastOneTickOrDuration() {
        val sample = WearLyricAnchor(5_000L, 100L, 1.5f, 0L)
        assertEquals(5_000L, sample.positionAt(50L, null))
        assertEquals(5_051L, sample.positionAt(134L, null))
        assertEquals(5_750L, sample.positionAt(5_000L, null))
        assertEquals(5_100L, WearLyricAnchor(5_000L, 0L, 0.5f, 5_100L).positionAt(500L, null))
    }

    @Test fun remoteLyricsAdvanceBetweenPollsButStopWhenPausedOrDisconnected() {
        val playing = WearLyricAnchor(10_000L, 900L, 1.5f, 0L, remote = true)
        assertEquals(12_250L, playing.positionAt(2_400L, null))
        assertEquals(13_000L, playing.positionAt(2_900L, null))
        assertEquals(13_750L, playing.positionAt(30_000L, null))
        val paused = WearLyricAnchor(1_000L, 900L, 0f, 0L, remote = true)
        assertEquals(1_000L, paused.positionAt(2_900L, null))
        assertEquals(850L, paused.positionAt(2_900L, 850L))
    }

    @Test fun fadeUsesSignedElapsedTimeAndRewindsWithoutAnimationLag() {
        val word = LyricWord("a", startTime = 100L, duration = 200L)
        assertEquals(0f, word.wearFadeAt(1_099L, 1_000L), 0f)
        assertEquals(0.5f, word.wearFadeAt(1_200L, 1_000L), 0f)
        assertEquals(1f, word.wearFadeAt(1_300L, 1_000L), 0f)
        assertEquals(0.25f, word.wearFadeAt(1_150L, 1_000L), 0f)
        val instant = LyricWord("b", startTime = 0L, duration = 0L)
        assertEquals(0f, instant.wearFadeAt(999L, 1_000L), 0f)
        assertEquals(1f, instant.wearFadeAt(1_000L, 1_000L), 0f)
    }
}
