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
class PlaybackQualitySettingsUiTest {
    @get:Rule val ui = createComposeRule()
    private val originalLocale = Strings.currentLocale
    @After fun restoreLocale() { Strings.currentLocale = originalLocale }

    @Test fun togglingNetworkModeShowsIndependentSelectorsAndFriendlyLabels() {
        Strings.currentLocale = "zh"
        val model = mutableStateOf(AppSetting(playQuality = "flac"))
        ui.setContent {
            LxMusicTheme(false) {
                SettingsGroup {
                    playbackQualityRows(model.value) { block -> model.value = model.value.block() }
                }
            }
        }
        ui.onNodeWithText("播放音质").assertIsDisplayed()
        ui.onNodeWithText("快速换源").assertIsDisplayed().performClick()
        ui.runOnIdle { assertFalse(model.value.fastToggleSource) }
        ui.onNodeWithText("快速换源").performClick()
        ui.runOnIdle { assertTrue(model.value.fastToggleSource) }
        ui.onNodeWithText("FLAC 无损").assertIsDisplayed()
        ui.onNodeWithText("Wi-Fi 优先音质").assertDoesNotExist()
        ui.onNodeWithText("按网络设置播放音质").performClick()
        ui.onNodeWithText("默认播放音质").assertIsDisplayed()
        ui.onNodeWithText("Wi-Fi 优先音质").assertIsDisplayed().performClick()
        ui.onNodeWithText("FLAC Hi-Res").assertIsDisplayed().performClick()
        ui.onNodeWithText("移动数据优先音质").assertIsDisplayed().performClick()
        ui.onNodeWithText("192k 较高").assertIsDisplayed().performClick()
        ui.runOnIdle {
            assertEquals("flac", model.value.playQuality)
            assertEquals("flac24bit", model.value.wifiPlayQuality)
            assertEquals("192k", model.value.mobilePlayQuality)
        }
        ui.onNodeWithText("FLAC Hi-Res").assertIsDisplayed()
        ui.onNodeWithText("192k 较高").assertIsDisplayed()
        ui.onNodeWithText("按网络设置播放音质").performClick()
        ui.onNodeWithText("播放音质").assertIsDisplayed()
        ui.onNodeWithText("Wi-Fi 优先音质").assertDoesNotExist()
        ui.onNodeWithText("按网络设置播放音质").performClick()
        ui.onNodeWithText("FLAC Hi-Res").assertIsDisplayed()
        ui.onNodeWithText("192k 较高").assertIsDisplayed()
    }

    @Test fun preferencesPersistIndependentlyAndBackupRestoreSupportsOldSettings() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = SettingsManager(context)
        val original = manager.getSettings()
        try {
            manager.restoreSettings(AppSetting(playQuality = "flac"))
            manager.transformSettings { copy(networkPlayQualityEnabled = true, wifiPlayQuality = "flac24bit", mobilePlayQuality = "192k") }
            manager.transformSettings { copy(networkPlayQualityEnabled = false, volume = 0.5f, fastToggleSource = false) }
            val persisted = SettingsManager(context).getSettings()
            assertFalse(persisted.networkPlayQualityEnabled)
            assertFalse(persisted.fastToggleSource)
            assertEquals("flac", persisted.playQuality)
            assertEquals("flac24bit", persisted.wifiPlayQuality)
            assertEquals("192k", persisted.mobilePlayQuality)
            assertEquals(0.5f, persisted.volume, 0.001f)
            manager.restoreSettings(AppSetting(playQuality = "320k"))
            val legacy = manager.getSettings()
            assertFalse(legacy.networkPlayQualityEnabled)
            assertTrue(legacy.fastToggleSource)
            assertNull(legacy.wifiPlayQuality)
            assertNull(legacy.mobilePlayQuality)
            assertEquals("320k", legacy.playQuality)
        } finally { manager.restoreSettings(original) }
    }
}
