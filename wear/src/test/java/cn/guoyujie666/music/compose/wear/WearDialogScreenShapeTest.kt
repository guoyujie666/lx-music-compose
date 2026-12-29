package cn.guoyujie666.music.compose.wear

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.wear.compose.material3.MaterialTheme
import cn.guoyujie666.music.compose.core.model.UserApiUpdateAlert
import cn.guoyujie666.music.compose.wear.settings.WearScreenType
import cn.guoyujie666.music.compose.wear.userapi.WearUserApiScreen
import cn.guoyujie666.music.compose.wear.userapi.WearUserApiUiState
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en-rUS-w227dp-h227dp-notround-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WearDialogScreenShapeTest {
    @get:Rule val ui = createComposeRule()

    @Test fun phoneDialogHonorsRoundOverrideAndReturnsToAuto() =
        verifyAlert(isWatch = false, native = WearScreenType.Square)

    @Config(sdk = [35], qualifiers = "en-rUS-w227dp-h227dp-round-xhdpi")
    @Test fun roundWatchDialogHonorsSquareOverrideAndReturnsToAuto() =
        verifyAlert(isWatch = true, native = WearScreenType.Round)

    private data class ButtonPixels(val width: Int, val height: Int, val rowWidths: List<Int>)

    private fun verifyAlert(isWatch: Boolean, native: WearScreenType) {
        val shape = mutableStateOf(WearScreenType.Auto)
        val alert = mutableStateOf<UserApiUpdateAlert?>(null)
        var dismissCount = 0
        ui.setContent {
            WearMusicScaffold(screenType = shape.value, isWatch = isWatch) {
                MaterialTheme(colorScheme = MaterialTheme.colorScheme.copy(
                    primary = Color.Magenta, onPrimary = Color.Black,
                )) {
                    WearUserApiScreen(
                        uiState = WearUserApiUiState(updateAlert = alert.value),
                        onImportFromFile = {}, onImportFromUrl = {},
                        onSelectSource = {}, onDeleteSource = {}, onReleaseEngine = {},
                        onDismissUpdateAlert = { dismissCount++; alert.value = null },
                    )
                }
            }
        }
        val done = ui.onNode(hasText("Done", ignoreCase = true) and hasClickAction())
        val update = UserApiUpdateAlert("Sample source", "New version", null)
        fun open(form: WearScreenType): ButtonPixels {
            ui.runOnIdle {
                shape.value = form
                alert.value = update
            }
            done.assertIsDisplayed()
            val image = done.captureToImage().toPixelMap()
            // This is the real update dialog action: its native curved EdgeButton
            // paints a different silhouette from the library's adaptive rectangular EdgeButton.
            val rows = (0 until image.height).map { y ->
                (0 until image.width).count { x ->
                    val color = image[x, y]
                    color.red > .8f && color.blue > .8f && color.green < .2f
                }
            }
            val profile = rows.filter { it > 0 }
            assertTrue("dialog action did not paint", profile.isNotEmpty())
            return ButtonPixels(image.width, image.height, profile)
        }
        fun close() {
            done.performClick()
            done.assertDoesNotExist()
            ui.onNodeWithTag("wear-user-api").assertIsDisplayed()
        }
        val automatic = open(WearScreenType.Auto)
        close()
        val explicitNative = open(native)
        close()
        val opposite = if (native == WearScreenType.Round) WearScreenType.Square else WearScreenType.Round
        val overridden = open(opposite)
        close()
        val restored = open(WearScreenType.Auto)
        close()

        // Both explicit same-shape and return to Auto must match the native
        // dialog, but an opposite override has visibly different geometry.
        assertEquals(automatic, explicitNative)
        assertEquals(automatic, restored)
        val round = if (native == WearScreenType.Round) automatic else overridden
        val square = if (native == WearScreenType.Square) automatic else overridden
        // The curved native button tapers into an ellipse at the bottom. The
        // square button has a wide plateau with much shallower corner rounding.
        fun bottomWidthRatio(pixels: ButtonPixels): Float {
            val rows = pixels.rowWidths
            return rows[(rows.lastIndex * .85f).toInt()].toFloat() / rows.max()
        }
        assertTrue("expected more taper in round button: round=${bottomWidthRatio(round)}, square=${bottomWidthRatio(square)}",
            bottomWidthRatio(round) + .08f < bottomWidthRatio(square))
        ui.runOnIdle { assertEquals(4, dismissCount) }
    }
}
