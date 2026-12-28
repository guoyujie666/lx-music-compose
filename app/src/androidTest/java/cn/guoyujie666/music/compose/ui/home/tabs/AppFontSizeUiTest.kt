package cn.guoyujie666.music.compose.ui.home.tabs

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.guoyujie666.music.compose.core.model.AppFontSize
import cn.guoyujie666.music.compose.ui.common.SettingsGroup
import cn.guoyujie666.music.compose.ui.theme.LxMusicTheme
import cn.guoyujie666.music.compose.ui.theme.WithSystemTextDensity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class AppFontSizeUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun changesLiveOnNarrowScreenAndKeepsDpAndLyricSize() {
        val options = listOf(AppFontSize.System to "System", AppFontSize.ExtraLarge to "Extra large")
        compose.setContent {
            val actual = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(actual.density, 1f)) {
                var size by remember { mutableStateOf(AppFontSize.System) }
                LxMusicTheme(darkTheme = false, appFontSize = size) {
                    Column(Modifier.width(280.dp)) {
                        Text("Settings", Modifier.testTag("text"), fontSize = 20.sp)
                        Box(Modifier.size(48.dp).testTag("touch"))
                        WithSystemTextDensity {
                            Text("Lyric", Modifier.testTag("lyric"), fontSize = 20.sp)
                        }
                        SettingsGroup {
                            choice("App font size", options, size) { size = it }
                        }
                    }
                }
            }
        }
        fun width(tag: String) = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot.width
        val oldTextWidth = width("text")
        val oldTouchWidth = width("touch")
        val oldLyricWidth = width("lyric")
        compose.onNodeWithText("App font size").performClick()
        compose.onNodeWithText("Extra large").performClick()
        assertTrue(width("text") > oldTextWidth * 1.15f)
        assertEquals(oldTouchWidth, width("touch"), 0.1f)
        assertEquals(oldLyricWidth, width("lyric"), 0.1f)
        // At large size the setting should remain reachable and allow reversing the choice.
        compose.onNodeWithText("App font size").performClick()
        compose.onNodeWithText("System").performClick()
        assertEquals(oldTextWidth, width("text"), 0.1f)
    }
}
