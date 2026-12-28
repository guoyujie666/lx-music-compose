package cn.guoyujie666.music.compose.ui.playdetail.components

import androidx.compose.foundation.layout.size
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
import androidx.test.filters.SdkSuppress
import cn.guoyujie666.music.compose.playerappearance.PlayerArtworkMesh
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import kotlin.math.abs

@SdkSuppress(minSdkVersion = 28)
class PlayerArtworkMeshUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun meshMovesInteriorAndKeepsCorners() {
        val phase = mutableLongStateOf(0L)
        val palette = listOf(0xffff0000, 0xff00ff00, 0xff0000ff,
            0xff00ffff, 0xffffff00, 0xffff00ff,
            0xff330033, 0xff003300, 0xff003333).map(Long::toInt)
        compose.setContent {
            PlayerArtworkMesh(palette, Color.Black, { phase.longValue }, Modifier.size(160.dp).testTag("mesh"))
        }
        fun capture() = compose.onNodeWithTag("mesh").captureToImage().toPixelMap()
        val before = capture()
        compose.runOnIdle { phase.longValue = 5_000_000_000L }
        val after = capture()
        fun difference(a: Color, b: Color) = abs(a.red - b.red) + abs(a.green - b.green) + abs(a.blue - b.blue)
        val w = before.width
        val h = before.height
        assertTrue("Mesh includes sampled color", before[1, 1].red > 0.1f)
        assertTrue("Opposite corner has different color", before[w - 2, 1].blue > 0.1f)
        assertTrue(difference(before[1, 1], after[1, 1]) < 0.03f)
        assertTrue(difference(before[w - 2, 1], after[w - 2, 1]) < 0.03f)
        var moving = 0
        for (y in h / 4 until h * 3 / 4 step 3) for (x in w / 4 until w * 3 / 4 step 3) {
            if (difference(before[x, y], after[x, y]) > 0.03f) moving++
        }
        assertTrue("The interior gradient must animate", moving > 10)
        assertEquals(5_000_000_000L, phase.longValue)
    }

    @Test fun stationaryPhaseAndPaletteReplacementUseStableMotionAndThemeFallback() {
        val phase = mutableLongStateOf(3_000_000_000L)
        val palette = mutableStateOf<List<Int>?>(List(9) { 0xffc04010.toInt() })
        val surface = Color(0xff202938)
        compose.setContent {
            PlayerArtworkMesh(palette.value, surface, { phase.longValue }, Modifier.size(100.dp).testTag("mesh"))
        }
        fun center(): Color {
            val pixels = compose.onNodeWithTag("mesh").captureToImage().toPixelMap()
            return pixels[pixels.width / 2, pixels.height / 2]
        }
        val paused = center()
        compose.mainClock.advanceTimeBy(2_000L)
        assertEquals(paused, center())
        compose.runOnIdle { palette.value = List(9) { 0xff1050c0.toInt() } }
        compose.mainClock.advanceTimeBy(350L)
        val next = center()
        assertTrue(paused.red > next.red && next.blue > paused.blue)
        compose.runOnIdle { palette.value = null }
        compose.mainClock.advanceTimeBy(350L)
        assertEquals(surface, center())
    }

    @Test fun missingPaletteFallsBackToSurface() {
        compose.setContent { PlayerArtworkMesh(null, Color.Black, { 0L }, Modifier.size(80.dp).testTag("mesh")) }
        val pixels = compose.onNodeWithTag("mesh").captureToImage().toPixelMap()
        assertEquals(Color.Black, pixels[pixels.width / 2, pixels.height / 2])
    }
}
