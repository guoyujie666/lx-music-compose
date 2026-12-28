package cn.guoyujie666.music.compose.ui.playdetail.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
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

    @Test fun completedHighlightCoversDescendersAcrossRowsAtMaximumLyricSize() {
        val time = mutableLongStateOf(0L)
        val style = mutableStateOf(LyricWordHighlightStyles.SWEEP)
        val words = listOf(LyricWord("gyp ", 100L, 900L), LyricWord("jq ", 1200L, 700L),
            LyricWord("gyp jq", 2000L, 700L))
        val line = LyricLine(0L, words.joinToString("") { it.text }, words = words)
        compose.setContent {
            MaterialTheme {
                Box(Modifier.width(150.dp).background(Color.Black).testTag("descenders")) {
                    WordLyricLine(line, { time.longValue }, true, false, style.value,
                        24.sp * 1.2f, FontWeight.Bold, Color.Gray, Color.Green, TextAlign.Left)
                }
            }
        }
        for (mode in listOf(LyricWordHighlightStyles.SWEEP, LyricWordHighlightStyles.FADE)) {
            compose.runOnIdle { style.value = mode; time.longValue = 0L }
            val dim = compose.onNodeWithTag("descenders").captureToImage().toPixelMap()
            compose.runOnIdle { time.longValue = 3000L }
            val complete = compose.onNodeWithTag("descenders").captureToImage().toPixelMap()
            var interior = 0
            var missed = 0
            for (y in 0 until dim.height) for (x in 0 until dim.width) {
                if (dim[x, y].red > 0.45f) {
                    interior++
                    if (complete[x, y].green - complete[x, y].red < 0.6f) missed++
                }
            }
            assertTrue("Expected visible glyph interiors", interior > 0)
            assertEquals("Completed $mode must cover descenders, including wrapped rows", 0, missed)
        }
    }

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
        val isSweep = style == LyricWordHighlightStyles.SWEEP
        // Both styles have only 50ms available to render this overlong word.
        // Sweep reserves the final 50ms of the row for a visible completed
        // frame; Fade retains its original deadline at the next row.
        val wordStartMs = if (isSweep) 900L else 950L
        val completionMs = if (isSweep) 1950L else 2000L
        val startMs = 1000L + wordStartMs
        val time = mutableLongStateOf(startMs - 1)
        val line = LyricLine(1000L, "MMMMMM", words = listOf(LyricWord("MMMMMM", wordStartMs, 900L)))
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
        val before = strengthAt(startMs - 1)
        val halfway = strengthAt(startMs + 25)
        val nearBoundary = strengthAt(completionMs - 1)
        val complete = strengthAt(completionMs)
        assertEquals(0f, before, 0f)
        assertTrue(halfway > 0f && halfway < nearBoundary)
        assertTrue(nearBoundary >= complete * 0.90f)
        if (isSweep) assertEquals(complete, strengthAt(1999L), 0.01f)
        assertEquals(complete, strengthAt(3000L), 0.01f)
    }

    @Test fun sweepLeadingFeatherDoesNotDimTheMathematicalCoveredHalf() {
        val time = mutableLongStateOf(500L)
        // Full-width block glyphs provide a contiguous, high-contrast pixel
        // footprint: the mathematical front at 50% falls exactly at its middle.
        val text = "████████"
        val line = LyricLine(0L, text, words = listOf(LyricWord(text, 0L, 1000L)))
        compose.setContent {
            MaterialTheme {
                Box(Modifier.width(300.dp).background(Color.Black).testTag("leading").padding(12.dp)) {
                    WordLyricLine(
                        line, { time.longValue }, true, false, LyricWordHighlightStyles.SWEEP,
                        22.sp, FontWeight.Normal, Color.Gray, Color.Green, TextAlign.Left,
                    )
                }
            }
        }
        val partial = compose.onNodeWithTag("leading").captureToImage().toPixelMap()
        compose.runOnIdle { time.longValue = 1000L }
        val complete = compose.onNodeWithTag("leading").captureToImage().toPixelMap()
        val visibleColumns = (0 until complete.width).filter { x ->
            (0 until complete.height).any { y -> complete[x, y].green - complete[x, y].red > 0.85f }
        }
        assertTrue(visibleColumns.isNotEmpty())
        val middle = (visibleColumns.first() + visibleColumns.last()) / 2f
        val tolerance = with(compose.density) { 2.dp.toPx() }
        // Ignore glyph anti-aliasing and allow ±2dp for the bounding-box-to-pixel
        // conversion. Every covered solid glyph column should stay bright through
        // the true front; the blend must lie on its UNSUNG side.
        var sungNearFront = 0
        var dimmedBeforeFront = 0
        var leadBlend = 0
        val probeWidth = with(compose.density) { 9.dp.toPx() }
        for (y in 0 until complete.height) for (x in visibleColumns) {
            val full = complete[x, y].green - complete[x, y].red
            if (full <= 0.85f) continue
            val now = partial[x, y].green - partial[x, y].red
            if (x >= middle - probeWidth && x <= middle - tolerance) {
                sungNearFront++
                if (now < full - 0.05f) dimmedBeforeFront++
            }
            if (x >= middle + tolerance && x <= middle + probeWidth && now > 0.04f && now < full - 0.05f) leadBlend++
        }
        assertTrue(sungNearFront > 0)
        assertEquals(0, dimmedBeforeFront)
        assertTrue("Expected blended pixels ahead of the true sweep frontier", leadBlend > 0)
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
