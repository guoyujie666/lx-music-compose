@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package cn.guoyujie666.music.compose.ui.common

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import cn.guoyujie666.music.compose.ui.theme.AppDropdownMenuPopup
import cn.guoyujie666.music.compose.ui.theme.LxMusicTheme
import cn.guoyujie666.music.compose.ui.theme.MenuShadowGutter
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w360dp-h640dp-port-mdpi", application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PopupShadowUiTest {
    @get:Rule val ui = createComposeRule()

    @Test fun visibleGroupHasShadowSpaceOnAllSidesAndGutterDismissesAtEachScale() {
        val scale = mutableStateOf(100)
        val expanded = mutableStateOf(false)
        var gutter = 0f
        var selected = 0
        ui.setContent {
            LxMusicTheme(false, uiScalePercent = scale.value) {
                gutter = with(LocalDensity.current) { MenuShadowGutter.roundToPx().toFloat() }
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Box {
                        TextButton(onClick = { expanded.value = true }) { Text("Open") }
                        AppDropdownMenuPopup(expanded.value, { expanded.value = false },
                            popupPositionProvider = remember { TouchMenuPositionProvider(null, 8) }) {
                            DropdownMenuGroup(
                                shapes = MenuDefaults.groupShapes(shape = MaterialTheme.shapes.largeIncreased),
                                modifier = Modifier.testTag("visibleMenu"),
                            ) {
                                DropdownMenuItem(onClick = { selected++; expanded.value = false }, text = { Text("Action") })
                            }
                        }
                    }
                }
            }
        }
        for (percent in listOf(80, 100, 120)) {
            ui.runOnIdle { scale.value = percent }
            ui.onNodeWithText("Open").performClick()
            val root = ui.onNode(isPopup(), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            val surface = ui.onNodeWithTag("visibleMenu", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            assertEquals(gutter, surface.left - root.left, 1f)
            assertEquals(gutter, surface.top - root.top, 1f)
            assertEquals(gutter, root.right - surface.right, 1f)
            assertEquals(gutter, root.bottom - surface.bottom, 1f)
            ui.onNodeWithText("Action").performClick()
            ui.onNodeWithText("Action").assertDoesNotExist()
            ui.onNodeWithText("Open").performClick()
            ui.onNode(isPopup(), useUnmergedTree = true).performTouchInput {
                click(Offset(2f, height / 2f))
            }
            ui.onNodeWithText("Action").assertDoesNotExist()
        }
        assertEquals(3, selected)
    }

    @Test fun tallExpressiveMenuStillScrollsToAndSelectsItsLastAction() {
        val expanded = mutableStateOf(false)
        var chosen = -1
        ui.setContent {
            LxMusicTheme(false, uiScalePercent = 120) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomEnd) {
                    Box {
                        TextButton(onClick = { expanded.value = true }) { Text("Open long menu") }
                        ExpressiveActionMenu(expanded.value, { expanded.value = false }) {
                            repeat(25) { index ->
                                DropdownMenuItem(
                                    onClick = { chosen = index; expanded.value = false },
                                    text = { Text("Action $index") },
                                )
                            }
                        }
                    }
                }
            }
        }
        ui.onNodeWithText("Open long menu").performClick()
        ui.onNodeWithText("Action 24").performScrollTo().assertIsDisplayed().performClick()
        ui.onNodeWithText("Action 24").assertDoesNotExist()
        assertEquals(24, chosen)
    }
}
