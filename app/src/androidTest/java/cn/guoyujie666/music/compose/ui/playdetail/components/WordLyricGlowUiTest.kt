package cn.guoyujie666.music.compose.ui.playdetail.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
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
class WordLyricGlowUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun fadeGlowStartsAndGrowsOnlyInTheFirstWord() = checkGlow(LyricWordHighlightStyles.FADE, 350L)

    @Test fun sweepGlowAdvancesAcrossTheFirstWordOnly() = checkGlow(LyricWordHighlightStyles.SWEEP, 550L)

    private fun checkGlow(style: String, partialTime: Long) {
        val time = mutableLongStateOf(0L)
        val words = listOf(LyricWord("MMMM ", 100L, 900L), LyricWord("MMMM", 2000L, 600L))
        val line = LyricLine(0L, words.joinToString("") { it.text }, words = words)
        compose.setContent {
            MaterialTheme {
                Box(Modifier.width(284.dp).background(Color.Black).testTag("lyrics").padding(12.dp)) {
                    WordLyricLine(
                        line, { time.longValue }, isActive = true, isPast = false, highlightStyle = style,
                        fontSize = 22.sp, fontWeight = FontWeight.Bold, dimColor = Color.Gray,
                        activeColor = Color.White,
                        glow = Shadow(Color.Green, blurRadius = with(LocalDensity.current) { 6.dp.toPx() }),
                        textAlign = TextAlign.Left,
                    )
                }
            }
        }
        data class Glow(val strength: Float, val rightmost: Int, val aboveInk: Float, val belowInk: Float)

        // Gray and white glyphs contribute nothing to green excess.
        fun glowScore(position: Long): Glow {
            compose.runOnIdle { time.longValue = position }
            val pixels = compose.onNodeWithTag("lyrics").captureToImage().toPixelMap()
            var score = 0f
            var rightmost = -1
            var topInk = pixels.height
            var bottomInk = -1
            val haloByRow = FloatArray(pixels.height)
            for (y in 0 until pixels.height) {
                for (x in 0 until pixels.width) {
                    val pixel = pixels[x, y]
                    if (pixel.red > 0.25f && pixel.blue > 0.25f && pixel.green - pixel.red < 0.02f) {
                        topInk = minOf(topInk, y)
                        bottomInk = maxOf(bottomInk, y)
                    }
                    if (pixel.green - pixel.red > 0.02f) {
                        val glow = pixel.green - pixel.red
                        score += glow
                        haloByRow[y] += glow
                        rightmost = maxOf(rightmost, x)
                    }
                }
            }
            return Glow(score, rightmost, haloByRow.take(topInk).sum(), haloByRow.drop(bottomInk + 1).sum())
        }
        val before = glowScore(0L)
        val partial = glowScore(partialTime)
        val firstComplete = glowScore(1100L)
        val bothComplete = glowScore(2700L)
        assertEquals(0f, before.strength, 0f)
        assertTrue(partial.strength > 0f && partial.strength < firstComplete.strength)
        if (style == LyricWordHighlightStyles.SWEEP) assertTrue(partial.rightmost < firstComplete.rightmost)
        assertTrue(firstComplete.rightmost < bothComplete.rightmost)
        assertTrue(firstComplete.aboveInk > 0f)
        assertTrue(firstComplete.belowInk < firstComplete.aboveInk * 0.1f)
    }
}
