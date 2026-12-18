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
        if (style == LyricWordHighlightStyles.SWEEP) assertTrue(partial.second < firstComplete.second)
        assertTrue(firstComplete.second < bothComplete.second)
        assertEquals(partial, highlight(partialTime))
    }
}
