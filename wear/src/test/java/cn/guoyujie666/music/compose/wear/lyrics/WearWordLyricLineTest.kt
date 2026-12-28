package cn.guoyujie666.music.compose.wear.lyrics

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.wear.compose.material3.MaterialTheme
import cn.guoyujie666.music.compose.core.lyric.LyricLine
import cn.guoyujie666.music.compose.core.lyric.LyricWord
import cn.guoyujie666.music.compose.core.model.LyricWordHighlightStyles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w192dp-h240dp-notround-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WearWordLyricLineTest {
    @get:Rule val compose = createComposeRule()

    @Test fun completedSweepAndFadeCoverAllDescendersAcrossRows() {
        val clock = mutableLongStateOf(0L)
        val style = mutableStateOf(LyricWordHighlightStyles.SWEEP)
        val words = listOf(LyricWord("gyp ", 100L, 800L), LyricWord("jq ", 1000L, 800L),
            LyricWord("gyp jq", 1900L, 900L))
        val line = LyricLine(0L, words.joinToString("") { it.text }, words = words)
        compose.setContent {
            MaterialTheme {
                Box(Modifier.width(110.dp).background(Color.Black).testTag("descenders")) {
                    WearWordLyricLine(line, clock, WearLyricFontSize.Large, Color.Gray, Color.Green, style.value)
                }
            }
        }
        for (mode in listOf(LyricWordHighlightStyles.SWEEP, LyricWordHighlightStyles.FADE)) {
            compose.runOnIdle { style.value = mode; clock.longValue = 0L }
            val dim = compose.onNodeWithTag("descenders").captureToImage().toPixelMap()
            compose.runOnIdle { clock.longValue = 3000L }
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

    @Test fun softEdgeBlendsColorsAndDoesNotDimCompletedWords() {
        val clock = mutableLongStateOf(0L)
        val words = listOf(LyricWord("MMMMMM", 100L, 900L), LyricWord(" X", 2000L, 600L))
        val line = LyricLine(0L, words.joinToString("") { it.text }, words = words)
        compose.setContent {
            MaterialTheme {
                Box(Modifier.width(182.dp).background(Color.Black).testTag("sweep")) {
                    WearWordLyricLine(line, clock, WearLyricFontSize.Large, Color.Gray, Color.Green,
                        LyricWordHighlightStyles.SWEEP)
                }
            }
        }
        fun pixels(position: Long): androidx.compose.ui.graphics.PixelMap {
            compose.runOnIdle { clock.longValue = position }
            return compose.onNodeWithTag("sweep").captureToImage().toPixelMap()
        }
        val dim = pixels(0L)
        val soft = pixels(550L)
        val complete = pixels(1100L)
        // At 50% the true front of the symmetric first word is its midpoint.
        // Use the completed glyphs to locate it instead of assuming font metrics.
        var left = complete.width
        var right = -1
        for (y in 0 until complete.height) for (x in 0 until complete.width) {
            if (complete[x, y].green - complete[x, y].red > 0.9f) {
                left = minOf(left, x)
                right = maxOf(right, x)
            }
        }
        val front = (left + right) / 2f
        var blendedPixels = 0
        var fullyLitPixels = 0
        var unsungPixels = 0
        var dimBehindFront = 0
        for (y in 0 until dim.height) for (x in 0 until dim.width) {
            val h = complete[x, y].green - complete[x, y].red
            val s = soft[x, y].green - soft[x, y].red
            // Count the interiors of glyphs only, ignoring antialiased edges.
            if (h > 0.9f && dim[x, y].red > 0.4f) {
                if (s > 0.05f && s < 0.9f) blendedPixels++
                if (s > 0.9f) fullyLitPixels++
                if (soft[x, y] == dim[x, y]) unsungPixels++
                if (x < front - 2f && s < 0.9f) dimBehindFront++
            }
        }
        assertTrue("The moving edge should blend into the dim text", blendedPixels > 0)
        assertTrue("Earlier characters remain fully highlighted", fullyLitPixels > 0)
        assertTrue("Later characters remain dim", unsungPixels > 0)
        assertEquals("Fully lit text must reach the real playhead rather than trail its feather", 0, dimBehindFront)
        val rewound = pixels(0L)
        for (y in 0 until dim.height) for (x in 0 until dim.width) {
            assertEquals(dim[x, y], rewound[x, y])
        }
    }
}
