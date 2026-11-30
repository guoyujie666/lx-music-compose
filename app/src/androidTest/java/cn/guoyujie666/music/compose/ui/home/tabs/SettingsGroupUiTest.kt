package cn.guoyujie666.music.compose.ui.home.tabs

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import cn.guoyujie666.music.compose.ui.common.SettingsGroup
import androidx.test.filters.SdkSuppress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class SettingsGroupUiTest {
    @get:Rule val compose = createComposeRule()

    @Test @SdkSuppress(minSdkVersion = 26)
    fun lightGroupUsesTheSameFillForSwitchesActionsAndSliders() = checkRowFill(dark = false)

    @Test @SdkSuppress(minSdkVersion = 26)
    fun darkGroupUsesTheSameFillForSwitchesActionsAndSliders() = checkRowFill(dark = true)

    private fun checkRowFill(dark: Boolean) {
        val scheme = if (dark) darkColorScheme() else lightColorScheme()
        compose.setContent {
            MaterialTheme(colorScheme = scheme) {
                Column(Modifier.fillMaxWidth().background(scheme.surface).testTag("sample")) {
                    SettingsGroup("样式") {
                        toggle("锁定", checked = false) {}
                        action("管理") {}
                        slider("窗口宽度", 246f, "246", 100f..800f) {}
                    }
                }
            }
        }
        val sample = compose.onNodeWithTag("sample")
        val pixels = sample.captureToImage().toPixelMap()
        val top = sample.fetchSemanticsNode().boundsInRoot.top
        val x = with(compose.density) { 8.dp.roundToPx() }
        assertNotEquals(scheme.surface.toArgb(), scheme.surfaceContainerHigh.toArgb())
        listOf(compose.onNodeWithText("锁定"), compose.onNodeWithText("管理"), compose.onNodeWithContentDescription("窗口宽度")).forEach { row ->
            val y = (row.fetchSemanticsNode().boundsInRoot.center.y - top).toInt()
            assertEquals(scheme.surfaceContainerHigh.toArgb(), pixels[x, y].toArgb())
        }
    }

    @Test fun highlightStyleIsUnavailableUntilHighlightingIsEnabled() {
        compose.setContent {
            var enabled by remember { mutableStateOf(false) }
            MaterialTheme {
                Column {
                    SettingsGroup("歌词交互") {
                        toggle("逐字高亮", checked = enabled) { enabled = it }
                        choice("高亮样式", listOf("fade" to "渐变"), "fade", enabled = enabled) {}
                    }
                }
            }
        }
        compose.onNodeWithText("高亮样式").assertIsNotEnabled()
        compose.onNodeWithText("逐字高亮").performClick()
        compose.onNodeWithText("高亮样式").performClick()
        compose.onNode(hasText("渐变") and hasAnyAncestor(isPopup())).assertIsSelected()
    }

    @Test fun choiceShowsCurrentSelectionInPopupAndClosesAfterSelection() {
        val options = listOf("system" to "跟随系统", "light" to "浅色", "dark" to "深色")
        val writes = mutableListOf<String>()
        compose.setContent {
            var mode by remember { mutableStateOf("system") }
            MaterialTheme {
                Column {
                    SettingsGroup("外观") {
                        choice("主题模式", options, mode) { writes += it; mode = it }
                    }
                }
            }
        }
        fun option(label: String) = compose.onNode(hasText(label) and hasAnyAncestor(isPopup()))
        compose.onNodeWithText("主题模式").performClick()
        option("跟随系统").assertIsSelected()
        option("深色").assertIsNotSelected().performClick()
        compose.onNode(isPopup()).assertDoesNotExist()
        compose.onNode(hasText("主题模式") and hasText("深色")).performClick()
        option("深色").assertIsSelected()
        compose.runOnIdle { assertEquals(listOf("dark"), writes) }
    }

    @Test fun menuFollowsTwoDifferentTouchPositionsInTheSameRow() {
        compose.setContent {
            MaterialTheme {
                Column(Modifier.fillMaxWidth()) {
                    SettingsGroup {
                        choice("菜单", listOf(0 to "默认", 1 to "另一项"), 0) {}
                    }
                }
            }
        }
        fun openAt(horizontalFraction: Float): Float {
            compose.onNodeWithText("菜单").performTouchInput { click(Offset(width * horizontalFraction, center.y)) }
            val item = compose.onNode(hasText("默认") and hasAnyAncestor(isPopup()))
            val screenX = item.fetchSemanticsNode().positionOnScreen.x
            item.performClick()
            compose.onNode(isPopup()).assertDoesNotExist()
            return screenX
        }
        val first = openAt(0.15f)
        val second = openAt(0.48f)
        assertTrue(second - first > with(compose.density) { 32.dp.toPx() })
    }

}
