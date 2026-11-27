package cn.guoyujie666.music.compose.ui.desktoplyric

import cn.guoyujie666.music.compose.core.lyric.LyricLine
import cn.guoyujie666.music.compose.core.lyric.LyricWord
import cn.guoyujie666.music.compose.core.model.AppSetting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopLyricStateTest {
    private val lyrics = listOf(
        LyricLine(500, "第一句", "first"),
        LyricLine(1500, "第二句", "second"),
        LyricLine(2500, "第三句", "third")
    )

    @Test fun seekingBackwardsAndAcrossBoundariesSelectsCorrectLine() {
        val render = { pos: Long -> desktopLyricCaption(lyrics, pos, "歌名", true, true).text }
        assertEquals("第三句", render(2500))
        assertEquals("第一句", render(1499))
        assertEquals("第二句", render(1500))
        assertEquals("歌名", render(499))
    }

    @Test fun pauseChangesPlayingStateWithoutClearingTheLineOrTranslation() {
        val playing = desktopLyricCaption(lyrics, 1500, "歌名", true, true)
        val paused = desktopLyricCaption(lyrics, 1500, "歌名", false, true)
        assertTrue(playing.playing)
        assertFalse(paused.playing)
        assertEquals(playing.copy(playing = false), paused)
        assertEquals("second", paused.translation)
        assertNull(desktopLyricCaption(lyrics, 1500, "歌名", true, false).translation)
    }

    @Test fun missingLyricsAndBlankTimingMarkersClearOldSongText() {
        assertEquals(DesktopLyricCaption("下一首"), desktopLyricCaption(emptyList(), 4444, "下一首", true, true))
        val gap = lyrics + LyricLine(3500, " ", "stale")
        assertEquals(DesktopLyricCaption("歌名"), desktopLyricCaption(gap, 3600, "歌名", true, true))
    }

    @Test fun duplicateTimestampsUseLastLineLikeThePlayer() {
        val sameTime = listOf(LyricLine(20, "old"), LyricLine(20, "new"))
        assertEquals("new", desktopLyricCaption(sameTime, 20, "song", true, false).text)
    }

    @Test fun multiLineModeShowsUpcomingLyricsAndSingleLineDoesNot() {
        val multi = DesktopLyricStyle.from(AppSetting(desktopLyricMaxLineNum = 2, isShowLyricTranslation = true))
        val first = desktopLyricFrame(lyrics, 0, "歌名", true, multi.presentation())
        assertEquals(listOf("第二句"), first.upcoming)
        assertEquals("first", first.translation)
        val single = DesktopLyricStyle.from(AppSetting(desktopLyricIsSingleLine = true, isShowLyricTranslation = true))
        val only = desktopLyricFrame(lyrics, 0, "歌名", true, single.presentation())
        assertTrue(only.upcoming.isEmpty())
        assertNull(only.translation)
    }

    @Test fun futureLinesSkipStaleDuplicatesAndEmptyMarkers() {
        val lines = lyrics.take(1) + LyricLine(700, "旧句") + LyricLine(700, "新句") +
            LyricLine(800, " ") + LyricLine(900, "尾句")
        val layout = DesktopLyricPresentation(3, showTranslation = false, wordHighlight = false)
        assertEquals(listOf("新句", "尾句"), desktopLyricFrame(lines, 0, "歌名", true, layout).upcoming)
        assertTrue(desktopLyricFrame(lines, lines.lastIndex, "歌名", true, layout).upcoming.isEmpty())
    }

    @Test fun timedWordRangesTrackPositionAndSurvivePause() {
        val lyric = LyricLine(500, "🎵好 好", words = listOf(
            LyricWord("🎵", 0, 100), LyricWord("好", 100, 100), LyricWord("好", 300, 100)
        ))
        val layout = DesktopLyricPresentation(2, showTranslation = false, wordHighlight = true)
        val frame = desktopLyricFrame(listOf(lyric), 0, "歌名", false, layout)
        assertFalse(frame.playing)
        val timing = checkNotNull(frame.words)
        assertEquals(listOf(0 to 2, 2 to 3, 4 to 5), timing.spans.map { it.from to it.to })
        assertEquals(0.5f, timing.progressAt(timing.spans[1], 650), 0f)
        assertEquals(0f, timing.progressAt(timing.spans[1], 599), 0f)
        assertEquals(1f, timing.progressAt(timing.spans[1], 700), 0f)
    }

    @Test fun noRealOrMatchingWordTimingFallsBackToLineMode() {
        val layout = DesktopLyricPresentation(1, showTranslation = false, wordHighlight = true)
        assertNull(desktopLyricFrame(lyrics, 0, "歌名", true, layout).words)
        val wrong = LyricLine(100, "歌词", words = listOf(LyricWord("其他文字", 0, 200)))
        assertNull(desktopLyricFrame(listOf(wrong), 0, "歌名", true, layout).words)
    }

    @Test fun backgroundOpacityIsIndependentOfWindowOpacityAndCanBeZero() {
        val style = DesktopLyricStyle.from(AppSetting(desktopLyricOpacity = 0.6f,
            desktopLyricBackgroundOpacity = 0f, desktopLyricWordHighlight = true))
        assertEquals(0.6f, style.opacity, 0f)
        assertEquals(0f, style.backgroundOpacity, 0f)
        assertTrue(style.presentation().wordHighlight)
    }

    @Test fun regularAndUpdatedWidthsStayInDensityIndependentUnitsAndOnScreen() {
        assertEquals(DesktopLyricPlacement(600, 440, 1420), desktopLyricPlacement(300, 450, 1600, 80, 1040, 1500, 2f))
        assertEquals(DesktopLyricPlacement(1040, 0, 0), desktopLyricPlacement(800, 450, -5, 80, 1040, 1500, 2f))
    }

    @Test fun lockRespectsSystemTouchThroughLimitAndUnlockRestoresUserOpacity() {
        assertEquals(0.8f, desktopLyricWindowAlpha(1f, true, 0.8f), 0f)
        assertEquals(0.5f, desktopLyricWindowAlpha(0.5f, true, 0.8f), 0f)
        assertEquals(1f, desktopLyricWindowAlpha(1f, false, 0.8f), 0f)
    }

    @Test fun importedStyleIsBoundedAndAnimationUsesStoredToggle() {
        val style = DesktopLyricStyle.from(AppSetting(
            desktopLyricEnable = true, desktopLyricIsLock = true, desktopLyricWidth = -100,
            desktopLyricMaxLineNum = 99, desktopLyricOpacity = Float.NaN,
            desktopLyricFontSize = 100, desktopLyricShowToggleAnima = false
        ))
        assertTrue(style.enabled)
        assertTrue(style.locked)
        assertFalse(style.animate)
        assertEquals(100, style.widthDp)
        assertEquals(15, style.maxLines)
        assertEquals(48, style.fontSize)
        assertEquals(1f, style.opacity, 0f)
    }
}
