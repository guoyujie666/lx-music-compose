package cn.guoyujie666.music.compose.ui.home.tabs

import android.app.Application
import android.content.Context
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.core.app.ApplicationProvider
import cn.guoyujie666.music.compose.core.model.AppSetting
import cn.guoyujie666.music.compose.core.setting.SettingsManager
import cn.guoyujie666.music.compose.ui.common.SettingsGroup
import cn.guoyujie666.music.compose.ui.i18n.Strings
import cn.guoyujie666.music.compose.ui.theme.LxMusicTheme
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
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
class SuperLyricSettingsUiTest {
    @get:Rule val ui = createComposeRule()
    private val originalLocale = Strings.currentLocale
    @After fun restoreLocale() { Strings.currentLocale = originalLocale }

    @Test fun switchIsDefaultOffAndOnlyShownOnSupportedApiLevel() {
        Strings.currentLocale = "zh"
        val model = mutableStateOf(AppSetting())
        val sdk = mutableStateOf(26)
        ui.setContent {
            LxMusicTheme(false) {
                SettingsGroup {
                    superLyricSettingsRow(model.value, { block -> model.value = model.value.block() }, sdk.value)
                }
            }
        }
        ui.onNodeWithText("SuperLyric 歌词").assertIsDisplayed()
        ui.runOnIdle { assertFalse(model.value.isShowSuperLyric) }
        ui.onNodeWithText("SuperLyric 歌词").performClick()
        ui.runOnIdle { assertTrue(model.value.isShowSuperLyric) }
        ui.onNodeWithText("SuperLyric 歌词").performClick()
        ui.runOnIdle { assertFalse(model.value.isShowSuperLyric); sdk.value = 24 }
        ui.onNodeWithText("SuperLyric 歌词").assertDoesNotExist()
    }

    @Test fun preferencePersistsAndOldJsonSettingsDefaultToDisabled() = runBlocking {
        val manager = SettingsManager(ApplicationProvider.getApplicationContext<Context>())
        val original = manager.getSettings()
        try {
            val legacy = Json.decodeFromString<AppSetting>("{}")
            assertFalse(legacy.isShowSuperLyric)
            manager.restoreSettings(legacy)
            manager.transformSettings { copy(isShowSuperLyric = true) }
            assertTrue(manager.getSettings().isShowSuperLyric)
            manager.transformSettings { copy(volume = 0.5f) }
            assertTrue(manager.getSettings().isShowSuperLyric)
            manager.restoreSettings(legacy)
            assertFalse(manager.getSettings().isShowSuperLyric)
        } finally {
            manager.restoreSettings(original)
        }
    }
}
