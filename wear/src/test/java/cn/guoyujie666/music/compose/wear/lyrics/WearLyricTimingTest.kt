package cn.guoyujie666.music.compose.wear.lyrics

import cn.guoyujie666.music.compose.core.lyric.LyricWord
import cn.guoyujie666.music.compose.core.model.LyricWordHighlightStyles
import org.junit.Assert.assertEquals
import org.junit.Test

class WearLyricTimingTest {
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
