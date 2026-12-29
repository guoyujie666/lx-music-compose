package cn.guoyujie666.music.compose.ui.home.tabs

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import cn.guoyujie666.music.compose.core.model.AppFontSize
import cn.guoyujie666.music.compose.ui.i18n.Strings
import cn.guoyujie666.music.compose.ui.theme.LxMusicTheme
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "zh-rCN-w360dp-h800dp-port-mdpi", application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LibraryActionsUiTest {
    @get:Rule val ui = createComposeRule()
    private val originalLocale = Strings.currentLocale
    @After fun restoreLocale() { Strings.currentLocale = originalLocale }

    private val keys = listOf("library_search", "select", "change_position")

    private fun assertLabelsFit() {
        keys.forEach { key ->
            val label = Strings.get(key)
            val results = mutableListOf<TextLayoutResult>()
            ui.onNodeWithText(label, useUnmergedTree = true)
                .assertIsDisplayed()
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
            assertEquals("Missing text layout: $label", 1, results.size)
            val result = results.single()
            // Robolectric can report maxWidth as paragraph width even for
            // short labels. Check actual glyph bounds and complete text instead.
            assertFalse("Height clipped: $label", result.didOverflowHeight)
            assertEquals("Truncated label: $label", label.length, result.getLineEnd(result.lineCount - 1, visibleEnd = true))
            assertFalse("Ellipsized label: $label", (0 until result.lineCount).any { result.isLineEllipsized(it) })
            for (offset in label.indices) {
                val glyph = result.getBoundingBox(offset)
                assertTrue("Glyph clipped: $label at $offset, $glyph / ${result.size}",
                    glyph.left >= -1f && glyph.right <= result.size.width + 1f)
            }
        }
    }

    @Test fun narrowChineseLabelsRemainFullyVisibleAndClickable() {
        Strings.currentLocale = "zh"
        val width = mutableStateOf(328.dp)
        val size = mutableStateOf(AppFontSize.Normal)
        val scale = mutableStateOf(100)
        val clicks = mutableListOf<Int>()
        ui.setContent {
            LxMusicTheme(false, appFontSize = size.value, uiScalePercent = scale.value) {
                Box(Modifier.width(width.value)) {
                    LibraryActions(true, true, { clicks += 0 }, { clicks += 1 }, { clicks += 2 })
                }
            }
        }
        assertLabelsFit()
        ui.runOnIdle { width.value = 280.dp }
        assertLabelsFit()
        ui.runOnIdle { width.value = 220.dp; size.value = AppFontSize.ExtraLarge; scale.value = 120 }
        assertLabelsFit()
        keys.forEach { ui.onNodeWithText(Strings.get(it)).performClick() }
        ui.runOnIdle { assertEquals(listOf(0, 1, 2), clicks) }
    }

    @Test fun longEnglishLabelsAndDisabledActionsStayAccessible() {
        Strings.currentLocale = "en"
        val enabled = mutableStateOf(false)
        ui.setContent {
            LxMusicTheme(false, appFontSize = AppFontSize.ExtraLarge, uiScalePercent = 120) {
                Box(Modifier.width(256.dp)) {
                    LibraryActions(enabled.value, false, {}, {}, {})
                }
            }
        }
        assertLabelsFit()
        keys.forEach { ui.onNodeWithText(Strings.get(it)).assertIsNotEnabled() }
        ui.runOnIdle { enabled.value = true }
        ui.onNodeWithText(Strings.get(keys[0])).assertIsEnabled()
        ui.onNodeWithText(Strings.get(keys[1])).assertIsEnabled()
        ui.onNodeWithText(Strings.get(keys[2])).assertIsNotEnabled()
    }
}
