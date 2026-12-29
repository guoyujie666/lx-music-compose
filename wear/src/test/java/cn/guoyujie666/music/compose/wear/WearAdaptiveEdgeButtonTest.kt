package cn.guoyujie666.music.compose.wear

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.wear.compose.foundation.LocalReduceMotion
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnState
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.*
import cn.guoyujie666.music.compose.wear.settings.WearScreenType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en-rUS-w227dp-h260dp-notround-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WearAdaptiveEdgeButtonTest {
    @get:Rule val ui = createComposeRule()

    @Composable private fun palette() = MaterialTheme.colorScheme.copy(
        primary = Color.Red, onPrimary = Color.Green, background = Color.Black,
    )

    @Test fun squareSizesAndPartialHeightUseRealEdgeSlotGeometry() {
        val sizes = listOf(EdgeButtonSize.ExtraSmall, EdgeButtonSize.Small,
            EdgeButtonSize.Medium, EdgeButtonSize.Large)
        var selected by mutableIntStateOf(0)
        var limit by mutableStateOf(120.dp)
        var enabled by mutableStateOf(true)
        var clicks = 0
        ui.setContent {
            WearScreenLayout(WearScreenType.Square, isWatch = false) {
                MaterialTheme(colorScheme = palette()) {
                    Box(Modifier.size(200.dp, limit).background(Color.Black).testTag("surface")) {
                        Box(Modifier.testTag("slot")) {
                            WearEdgeButton({ clicks++ }, Modifier.testTag("action"), sizes[selected], enabled) {
                                Box(Modifier.size(14.dp).background(Color.Green))
                            }
                        }
                    }
                }
            }
        }
        // The old flattened Button ignored the supplied EdgeButtonSize and did
        // not advertise these native slot heights (container + 3dp each side).
        for ((index, height) in listOf(52, 62, 76, 102).withIndex()) {
            ui.runOnIdle { selected = index }
            ui.onNodeWithTag("slot").assertHeightIsEqualTo(height.dp)
            ui.onNodeWithTag("action").assertHeightIsEqualTo((height - 6).dp)
        }
        ui.runOnIdle { selected = 1 }
        ui.onNodeWithTag("action").assertIsEnabled().performTouchInput { click() }
        ui.runOnIdle { assertEquals(1, clicks); enabled = false }
        ui.onNodeWithTag("action").assertIsNotEnabled().performTouchInput { click() }
        ui.runOnIdle { assertEquals(1, clicks); enabled = true; limit = 32.dp }
        ui.onNodeWithTag("slot").assertHeightIsEqualTo(32.dp)
        val partial = ui.onNodeWithTag("surface").captureToImage().toPixelMap()
        // As the available height falls, the container is still present but
        // text/icon content has vanished. This must be driven by measurement,
        // not a separate time-dependent transition or a simulated state flag.
        assertTrue(partial[100, 16].red > .3f)
        assertTrue(partial[100, 16].green < .1f)
        ui.runOnIdle { limit = 9.dp }
        val tiny = ui.onNodeWithTag("surface").captureToImage().toPixelMap()
        assertTrue(tiny[100, 4].red < .1f)
    }

    @Test fun realTransformingListRevealsAndHidesEdgeActionAndAcceptsTouch() {
        lateinit var state: TransformingLazyColumnState
        lateinit var scope: CoroutineScope
        var clicks = 0
        ui.setContent {
            WearScreenLayout(WearScreenType.Square, isWatch = true) {
                MaterialTheme(colorScheme = palette()) {
                    state = rememberTransformingLazyColumnState()
                    scope = rememberCoroutineScope()
                    ScreenScaffold(
                        scrollState = state,
                        modifier = Modifier.fillMaxSize().background(Color.Black).testTag("surface"),
                        edgeButton = {
                            WearEdgeButton({ clicks++ }, Modifier.testTag("action"), EdgeButtonSize.Small) { Text("Finish") }
                        },
                        contentPadding = PaddingValues(8.dp),
                        // Exercise the actual app's revised library indicator alongside the edge.
                        scrollIndicator = { CaptureAwareScrollIndicator(state) },
                    ) { padding ->
                        TransformingLazyColumn(
                            Modifier.fillMaxSize().testTag("list"),
                            state = state, contentPadding = padding,
                        ) {
                            items(20) { Text("Item $it", Modifier.height(44.dp)) }
                        }
                    }
                }
            }
        }
        fun redBottomPixels(): Int {
            val frame = ui.onNodeWithTag("surface").captureToImage().toPixelMap()
            return (frame.height - 65 until frame.height).sumOf { y ->
                (5 until frame.width - 5).count { x ->
                    val c = frame[x, y]
                    c.red > .8f && c.green < .1f && c.blue < .1f
                }
            }
        }
        assertEquals(0, redBottomPixels())
        ui.runOnIdle { scope.launch { state.scrollToItem(19) } }
        repeat(2) { ui.onNodeWithTag("list").performTouchInput { swipeUp(durationMillis = 400) } }
        ui.waitForIdle()
        assertTrue("real scaffold must reveal the bottom container", redBottomPixels() > 3000)
        ui.onNodeWithTag("action").assertHeightIsEqualTo(56.dp).performTouchInput { click() }
        ui.runOnIdle { assertEquals(1, clicks); scope.launch { state.scrollToItem(0) } }
        ui.waitForIdle()
        assertEquals(0, redBottomPixels())
    }

    @Test fun forcedRoundMatchesNativeAndSquareDoesNotForceAccessibilityMotion() {
        var native by mutableStateOf(false)
        var shape by mutableStateOf(WearScreenType.Round)
        var reduceMotion by mutableStateOf(false)
        var observed = false
        ui.setContent {
            CompositionLocalProvider(LocalReduceMotion provides reduceMotion) {
                WearScreenLayout(shape, isWatch = false) {
                    MaterialTheme(colorScheme = palette()) {
                        Box(Modifier.size(200.dp, 90.dp).background(Color.Black).testTag("surface")) {
                            if (native) EdgeButton({}, buttonSize = EdgeButtonSize.Small) { Spacer(Modifier.size(10.dp)) }
                            else WearEdgeButton({}, buttonSize = EdgeButtonSize.Small) {
                                val setting = LocalReduceMotion.current
                                SideEffect { observed = setting }
                                Spacer(Modifier.size(10.dp))
                            }
                        }
                    }
                }
            }
        }
        val adaptive = ui.onNodeWithTag("surface").captureToImage().toPixelMap()
        ui.runOnIdle { native = true }
        val original = ui.onNodeWithTag("surface").captureToImage().toPixelMap()
        for (y in 0 until original.height) for (x in 0 until original.width)
            assertEquals(original[x,y], adaptive[x,y])
        ui.runOnIdle { native = false; shape = WearScreenType.Square }
        val square = ui.onNodeWithTag("surface").captureToImage().toPixelMap()
        assertTrue((0 until square.height).any { y -> (0 until square.width).any { x -> square[x,y] != adaptive[x,y] } })
        ui.runOnIdle { assertFalse(observed); reduceMotion = true }
        ui.runOnIdle { assertTrue(observed) }
    }
}
