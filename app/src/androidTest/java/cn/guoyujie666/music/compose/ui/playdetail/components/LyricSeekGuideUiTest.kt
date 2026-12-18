package cn.guoyujie666.music.compose.ui.playdetail.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import cn.guoyujie666.music.compose.core.lyric.LyricLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class LyricSeekGuideUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun singleFrameSeekExitsPreviewAndCentersActualPositionWhilePaused() {
        val lyrics = List(50) { LyricLine(timeMs = 1_000L * it, text = "Line $it") }
        val revision = mutableLongStateOf(0L)
        var playerPosition = 10_000L
        compose.setContent {
            MaterialTheme {
                LyricView(
                    lyrics, currentTime = 10_000L, isPlaying = false,
                    positionProvider = { playerPosition }, seekRevision = revision.longValue,
                    modifier = Modifier.testTag("lyrics"),
                )
            }
        }
        val area = compose.onNodeWithTag("lyrics")
        area.performTouchInput { swipe(center, Offset(center.x, height * 0.35f), durationMillis = 600) }
        val guide = compose.onNode(hasContentDescription("播放") or hasContentDescription("Play"))
        guide.assertExists()
        for (line in listOf(43, 2)) {
            compose.runOnIdle {
                playerPosition = line * 1_000L
                revision.longValue++
            }
            guide.assertDoesNotExist()
            val bounds = area.fetchSemanticsNode().boundsInRoot
            val row = compose.onNodeWithText("Line $line").fetchSemanticsNode().boundsInRoot
            assertEquals(bounds.center.y, row.center.y, 2f)
        }
    }

    @Test fun guideRemainsCenteredWhileLyricsScroll() {
        val lyrics = List(30) { LyricLine(timeMs = 10_000L * it, text = "Line $it") }
        var seekTime: Long? = null
        compose.setContent {
            MaterialTheme {
                LyricView(lyrics, currentTime = 100_000L, onSeekToLine = { seekTime = it }, modifier = Modifier.testTag("lyrics"))
            }
        }

        val area = compose.onNodeWithTag("lyrics")
        val guide = compose.onNode(hasContentDescription("播放") or hasContentDescription("Play"))
        val bounds = area.fetchSemanticsNode().boundsInRoot
        for (fraction in listOf(0.38f, 0.25f)) {
            area.performTouchInput { swipe(center, Offset(center.x, height * fraction), durationMillis = 600) }
            val button = guide.fetchSemanticsNode().boundsInRoot
            assertEquals(bounds.center.y, button.center.y, 2f)
            assertTrue(button.width > button.height)
            compose.runOnIdle { assertEquals(null, seekTime) }
        }

        guide.performClick()
        compose.runOnIdle { assertTrue((seekTime ?: -1L) > 100_000L) }
        guide.assertDoesNotExist()
    }
}
