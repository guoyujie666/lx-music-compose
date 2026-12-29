package cn.guoyujie666.music.compose.wear.lyrics

import cn.guoyujie666.music.compose.core.lyric.LyricWord
import cn.guoyujie666.music.compose.core.model.LyricWordHighlightStyles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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

    @Test fun browseNeverAutoReturnsWhenPausedOrActivelyScrolling() {
        assertFalse(shouldAutoReturnFromBrowse(browsing = true, isPlaying = false, isUserScrolling = false))
        assertFalse(shouldAutoReturnFromBrowse(browsing = true, isPlaying = true, isUserScrolling = true))
        assertFalse(shouldAutoReturnFromBrowse(browsing = false, isPlaying = true, isUserScrolling = false))
        assertTrue(shouldAutoReturnFromBrowse(browsing = true, isPlaying = true, isUserScrolling = false))
    }

    @Test fun contextualAlphaAndScaleFadeGracefullyAndBrightenWhileBrowsing() {
        assertEquals(1f, lyricLineTargetAlpha(4, 4, isTimed = true, browsing = false), 0f)
        assertTrue(lyricLineTargetAlpha(3, 4, isTimed = true, browsing = false) > lyricLineTargetAlpha(2, 4, isTimed = true, browsing = false))
        assertTrue(lyricLineTargetAlpha(2, 4, isTimed = true, browsing = false) > lyricLineTargetAlpha(0, 4, isTimed = true, browsing = false))
        assertTrue(lyricLineTargetAlpha(0, 4, isTimed = true, browsing = true) > 0.8f)

        assertEquals(1.04f, lyricLineTargetScale(4, 4, isTimed = true, browsing = false), 0.001f)
        assertTrue(lyricLineTargetScale(3, 4, isTimed = true, browsing = false) < 1f)
        assertTrue(lyricLineTargetScale(0, 4, isTimed = true, browsing = true) > lyricLineTargetScale(0, 4, isTimed = true, browsing = false))
    }

    @Test fun lazyCenterDeltaAccountsForContentPaddingAndViewportBounds() {
        // Symmetric content padding (viewportStartOffset = -240, viewportEndOffset = +240 -> center = 0)
        assertEquals(30f, lyricLazyCenterDelta(itemOffset = 0, itemSize = 60, viewportStartOffset = -240, viewportEndOffset = 240), 0.01f)
        assertEquals(0f, lyricLazyCenterDelta(itemOffset = -30, itemSize = 60, viewportStartOffset = -240, viewportEndOffset = 240), 0.01f)
        // Zero content padding (viewport 0..480 -> center = 240)
        assertEquals(0f, lyricLazyCenterDelta(itemOffset = 210, itemSize = 60, viewportStartOffset = 0, viewportEndOffset = 480), 0.01f)
        assertEquals(-40f, lyricLazyCenterDelta(itemOffset = 170, itemSize = 60, viewportStartOffset = 0, viewportEndOffset = 480), 0.01f)
    }

    @Test fun criticallyDampedSpringConvergesSmoothlyWithoutOvershoot() {
        var remaining = 120f
        var velocity = 0f
        repeat(120) { // ~1.92s at 60fps
            val step = lyricSpringTrackStep(
                deltaPx = remaining,
                velocityPxPerSec = velocity,
                dtSec = 0.016f,
                omega = 5.6f,
            )
            remaining -= step.stepPx
            velocity = step.nextVelocityPxPerSec
            // Critically damped spring starting from rest must NEVER overshoot below 0.
            assertTrue("Spring overshot target: remaining=$remaining", remaining >= -0.05f)
        }
        assertTrue("Spring failed to settle: remaining=$remaining", kotlin.math.abs(remaining) < 0.25f)
        assertTrue("Spring residual velocity too high: velocity=$velocity", kotlin.math.abs(velocity) < 2f)
    }

    @Test fun autoScrollDurationIsSmoothAndGentlerWhenReturningFromBrowse() {
        val lineStep = lyricAutoScrollDurationMs(distancePx = 48f, viewportHeightPx = 300, returningFromBrowse = false)
        val browseReturn = lyricAutoScrollDurationMs(distancePx = 48f, viewportHeightPx = 300, returningFromBrowse = true)
        assertTrue(lineStep in 520..780)
        assertTrue(browseReturn in 660..900)
        assertTrue(browseReturn > lineStep)
    }
}
