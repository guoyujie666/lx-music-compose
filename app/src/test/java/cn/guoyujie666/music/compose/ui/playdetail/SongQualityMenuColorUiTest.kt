@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package cn.guoyujie666.music.compose.ui.playdetail

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import cn.guoyujie666.music.compose.core.model.ThemeColorSettings
import cn.guoyujie666.music.compose.core.model.ThemeColorStyle
import cn.guoyujie666.music.compose.core.player.AudioStreamInfo
import cn.guoyujie666.music.compose.core.player.ProbedStream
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
class SongQualityMenuColorUiTest {
    @get:Rule val ui = createComposeRule()
    private val originalLocale = Strings.currentLocale
    @After fun restoreLocale() { Strings.currentLocale = originalLocale }

    private fun textColor(text: String): Color {
        val layouts = mutableListOf<TextLayoutResult>()
        ui.onNodeWithText(text, useUnmergedTree = true).assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        return layouts.single().layoutInput.style.color
    }

    private fun contrast(a: Color, b: Color): Float {
        val x = a.luminance()
        val y = b.luminance()
        return (maxOf(x, y) + .05f) / (minOf(x, y) + .05f)
    }

    @Test fun selectedStreamMetadataUsesNativeSelectedTextColorAcrossArtworkAndDarkMode() {
        Strings.currentLocale = "zh"
        val dark = mutableStateOf(true)
        val seed = mutableStateOf(0xFFB76920.toInt())
        val current = mutableStateOf("flac24bit")
        val settings = ThemeColorSettings(
            style = ThemeColorStyle.Expressive,
            dynamicBackground = true,
            dynamicCoverColors = true,
        )
        val hires = AudioStreamInfo(codec = "FLAC", kbps = 969, bits = 16, sampleRate = 44100, channels = 2, bytes = 30300000)
        val normal = AudioStreamInfo(codec = "MP3", kbps = 320, sampleRate = 44100, channels = 2, bytes = 10000000)
        var selectedText = Color.Unspecified
        var selectedBackground = Color.Unspecified
        var normalText = Color.Unspecified
        var normalBackground = Color.Unspecified
        ui.setContent {
            LxMusicTheme(dark.value, settings, artworkSeed = seed.value) {
                val colors = MenuDefaults.selectableItemColors()
                val scheme = MaterialTheme.colorScheme
                SideEffect {
                    selectedText = colors.selectedTextColor
                    selectedBackground = colors.selectedContainerColor
                    normalText = scheme.onSurfaceVariant
                    normalBackground = scheme.surfaceContainerLow
                }
                Box(Modifier.fillMaxSize()) {
                    SongQualityMenu(
                        current = current.value,
                        probe = { tier -> when (tier) {
                            "flac24bit" -> ProbedStream("https://test.invalid/hires", hires)
                            "320k" -> ProbedStream("https://test.invalid/mp3", normal)
                            else -> null
                        } },
                        onSelect = { quality, _ -> current.value = quality; true },
                    )
                }
            }
        }
        fun assertMenuColors(hiResSelected: Boolean) {
            val selectedInfo = if (hiResSelected) hires else normal
            val otherInfo = if (hiResSelected) normal else hires
            val title = if (hiResSelected) "FLAC Hi-Res" else "320k 高品"
            val selectedColor = textColor(requireNotNull(selectedInfo.description()))
            val otherColor = textColor(requireNotNull(otherInfo.description()))
            assertEquals("Selected subtitle must follow native menu label", textColor(title), selectedColor)
            assertEquals(selectedText, selectedColor)
            assertEquals(normalText, otherColor)
            assertTrue("Selected metadata contrast", contrast(selectedColor, selectedBackground) >= 4.5f)
            assertTrue("Unselected metadata contrast", contrast(otherColor, normalBackground) >= 4.5f)
        }
        ui.onNodeWithContentDescription(Strings.get("switch_quality")).performClick()
        assertMenuColors(true)
        ui.runOnIdle { dark.value = false }
        assertMenuColors(true)
        ui.runOnIdle { dark.value = true; seed.value = 0xFF5266B3.toInt() }
        assertMenuColors(true)
        ui.onNodeWithText("320k 高品").performClick()
        ui.onNodeWithContentDescription(Strings.get("switch_quality")).performClick()
        assertMenuColors(false)
    }
}
