package cn.guoyujie666.music.compose.wear

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.wear.compose.foundation.LocalReduceMotion
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.TimeSource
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
class WearDialogMotionTest {
    @get:Rule val ui = createComposeRule()

    @Test fun squareWatchAnimatesDialogAndKeepsItsTextUntilExitCompletes() = checkDialog(false)
    @Test fun reducedMotionSkipsDialogZoom() = checkDialog(true)

    private fun checkDialog(reduceMotion: Boolean) {
        val target = mutableStateOf<String?>(null)
        ui.mainClock.autoAdvance = false
        ui.setContent {
            CompositionLocalProvider(LocalReduceMotion provides reduceMotion) {
                WearMusicScaffold(isWatch = true) {
                    WearDialog(target = target.value, onDismissRequest = { target.value = null }) { name ->
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Box(Modifier.size(64.dp).background(Color.Red))
                            Text(name, Modifier.align(Alignment.BottomCenter))
                        }
                    }
                }
            }
        }
        fun redWidth(): Int {
            val pixels = ui.onRoot().captureToImage().toPixelMap()
            return (0 until pixels.width).count { pixels[it, pixels.height / 2].red > 0.15f }
        }
        ui.mainClock.advanceTimeBy(500)
        target.value = "Example"
        val entering = List(10) {
            ui.mainClock.advanceTimeBy(32)
            redWidth()
        }
        ui.mainClock.advanceTimeBy(700)
        val settled = redWidth()
        assertTrue(settled > 0)
        assertEquals("entering=$entering settled=$settled", !reduceMotion, entering.max() > settled)
        target.value = null
        ui.mainClock.advanceTimeBy(48)
        ui.waitForIdle()
        if (!reduceMotion) ui.onNodeWithText("Example").assertExists()
        ui.mainClock.advanceTimeBy(700)
        ui.waitForIdle()
        ui.mainClock.advanceTimeByFrame()
        ui.onNodeWithText("Example").assertDoesNotExist()
        assertEquals(0, redWidth())
    }

    @Test fun timeStaysAtTopOnSquareWatch() = assertClockPinned()

    @Test
    @Config(qualifiers = "w227dp-h227dp-round-xhdpi")
    fun timeStaysAtTopOnRoundWatch() = assertClockPinned()

    private fun assertClockPinned() {
        val clock = object : TimeSource { @Composable override fun currentTime() = "10:10" }
        ui.setContent {
            WearMusicScaffold(isWatch = true, timeSource = clock) {
                val state = rememberTransformingLazyColumnState()
                ScreenScaffold(scrollState = state) { padding ->
                    TransformingLazyColumn(
                        modifier = Modifier.fillMaxSize(), state = state, contentPadding = padding,
                    ) {
                        items(30) { Box(Modifier.height(44.dp).fillMaxWidth()) }
                    }
                }
            }
        }
        fun timePixels(): List<Int> {
            val pixels = ui.onRoot().captureToImage().toPixelMap()
            return buildList {
                for (y in 0 until pixels.height / 7) for (x in pixels.width / 3 until pixels.width * 2 / 3) {
                    if (pixels[x, y].green > 0.5f) add(y * pixels.width + x)
                }
            }
        }
        val before = timePixels()
        assertTrue(before.isNotEmpty())
        ui.onNode(hasScrollToIndexAction()).performScrollToIndex(14)
        assertEquals(before, timePixels())
    }
}
