package cn.guoyujie666.music.compose.ui.playdetail.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.test.filters.SdkSuppress
import cn.guoyujie666.music.compose.core.lyric.LyricLine
import cn.guoyujie666.music.compose.core.lyric.LyricWord
import cn.guoyujie666.music.compose.core.model.LyricWordHighlightStyles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@SdkSuppress(minSdkVersion = 28)
class WordLyricHighlightUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun fadeHighlightStartsAndGrowsOnlyInTheFirstWord() = checkHighlight(LyricWordHighlightStyles.FADE, 350L)

    @Test fun sweepHighlightAdvancesAcrossTheFirstWordOnly() = checkHighlight(LyricWordHighlightStyles.SWEEP, 550L)

    @Test fun sweepHasAColorTransitionAtTheMovingEdgeAndKeepsSungText() {
        val time = mutableLongStateOf(550L)
        val words = listOf(LyricWord("MMMMMM", 100L, 900L), LyricWord(" X", 2000L, 600L))
        val line = LyricLine(0L, words.joinToString("") { it.text }, words = words)
        compose.setContent {
            MaterialTheme {
                Box(Modifier.width(284.dp).background(Color.Black).testTag("sweep").padding(12.dp)) {
                    WordLyricLine(line, { time.longValue }, true, false, LyricWordHighlightStyles.SWEEP,
                        22.sp, FontWeight.Bold, Color.Gray, Color.Green, TextAlign.Left)
                }
            }
        }
        fun pixels() = compose.onNodeWithTag("sweep").captureToImage().toPixelMap()
        val partial = pixels()
        compose.runOnIdle { time.longValue = 1100L }
        val complete = pixels()
        var intermediatePixels = 0
        var unchangedHighlightPixels = 0
        var futurePixels = 0
        for (y in 0 until complete.height) for (x in 0 until complete.width) {
            val full = complete[x, y].green - complete[x, y].red
            val now = partial[x, y].green - partial[x, y].red
            // Compare the same fully covered glyph pixels, avoiding anti-aliasing
            // of glyph outlines being mistaken for the moving color transition.
            if (full > 0.85f && now > 0.04f && full - now > 0.08f) intermediatePixels++
            if (full > 0.85f && kotlin.math.abs(full - now) < 0.02f) unchangedHighlightPixels++
            if (full > 0.85f && now < 0.02f) futurePixels++
        }
        assertTrue("Expected a gradual color change near the sweep edge", intermediatePixels > 0)
        assertTrue("Fully sung text must stay bright", unchangedHighlightPixels > 0)
        assertTrue("Future text must remain dim", futurePixels > 0)
        compose.runOnIdle { time.longValue = 550L }
        val repeated = pixels()
        for (y in 0 until partial.height) for (x in 0 until partial.width) {
            assertEquals(partial[x, y], repeated[x, y])
        }
    }

    @Test fun fadeFinishesBeforeNextLineEvenWhenMinimumFadeWouldOverlap() =
        checkOverlappingWordCompletes(LyricWordHighlightStyles.FADE)

    @Test fun sweepFinishesBeforeNextLineEvenWhenRawWordDurationWouldOverlap() =
        checkOverlappingWordCompletes(LyricWordHighlightStyles.SWEEP)

    private fun checkOverlappingWordCompletes(style: String) {
        val time = mutableLongStateOf(1949L)
        // Only 50 ms remain until the next lyric row, despite a malformed
        // 900 ms word duration and the ordinary fade minimum of 100 ms.
        val line = LyricLine(1000L, "MMMMMM", words = listOf(LyricWord("MMMMMM", 950L, 900L)))
        compose.setContent {
            MaterialTheme {
                Box(Modifier.width(284.dp).background(Color.Black).testTag("boundary").padding(12.dp)) {
                    WordLyricLine(
                        line, { time.longValue }, true, false, style, 22.sp, FontWeight.Bold,
                        Color.Gray, Color.Green, TextAlign.Left, nextLineStartMs = 2000L,
                    )
                }
            }
        }
        fun strengthAt(position: Long): Float {
            compose.runOnIdle { time.longValue = position }
            val pixels = compose.onNodeWithTag("boundary").captureToImage().toPixelMap()
            var strength = 0f
            for (y in 0 until pixels.height) for (x in 0 until pixels.width) {
                val pixel = pixels[x, y]
                strength += (pixel.green - pixel.red).coerceAtLeast(0f)
            }
            return strength
        }
        val before = strengthAt(1949L)
        val halfway = strengthAt(1975L)
        val nearBoundary = strengthAt(1999L)
        val complete = strengthAt(2000L)
        assertEquals(0f, before, 0f)
        assertTrue(halfway > 0f && halfway < nearBoundary)
        assertTrue(nearBoundary >= complete * 0.90f)
        assertEquals(complete, strengthAt(3000L), 0.01f)
    }

    private fun checkHighlight(style: String, partialTime: Long) {
        val time = mutableLongStateOf(0L)
        val words = listOf(LyricWord("MMMM ", 100L, 900L), LyricWord("MMMM", 2000L, 600L))
        val line = LyricLine(0L, words.joinToString("") { it.text }, words = words)
        compose.setContent {
            MaterialTheme {
                Box(Modifier.width(284.dp).background(Color.Black).testTag("lyrics").padding(12.dp)) {
                    WordLyricLine(
                        line, { time.longValue }, isActive = true, isPast = false, highlightStyle = style,
                        fontSize = 22.sp, fontWeight = FontWeight.Bold, dimColor = Color.Gray,
                        activeColor = Color.Green,
                        textAlign = TextAlign.Left,
                    )
                }
            }
        }
        fun highlight(position: Long): Pair<Float, Int> {
            compose.runOnIdle { time.longValue = position }
            val pixels = compose.onNodeWithTag("lyrics").captureToImage().toPixelMap()
            var strength = 0f
            var rightmost = -1
            for (y in 0 until pixels.height) {
                for (x in 0 until pixels.width) {
                    val pixel = pixels[x, y]
                    val green = pixel.green - pixel.red
                    if (green > 0.02f) {
                        strength += green
                        rightmost = maxOf(rightmost, x)
                    }
                }
            }
            return strength to rightmost
        }
        val before = highlight(0L)
        val partial = highlight(partialTime)
        val firstComplete = highlight(1100L)
        val bothComplete = highlight(2700L)
        assertEquals(0f, before.first, 0f)
        assertTrue(partial.first > 0f && partial.first < firstComplete.first)
        if (style != LyricWordHighlightStyles.FADE) assertTrue(partial.second < firstComplete.second)
        assertTrue(firstComplete.second < bothComplete.second)
        assertEquals(partial, highlight(partialTime))
    }
}
