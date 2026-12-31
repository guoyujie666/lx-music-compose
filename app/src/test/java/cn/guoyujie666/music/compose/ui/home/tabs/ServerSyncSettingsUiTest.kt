package cn.guoyujie666.music.compose.ui.home.tabs

import android.app.Application
import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.core.app.ApplicationProvider
import cn.guoyujie666.music.compose.core.model.AppSetting
import cn.guoyujie666.music.compose.core.setting.SettingsManager
import cn.guoyujie666.music.compose.core.setting.saveServerSyncAddress
import cn.guoyujie666.music.compose.core.setting.syncHistoryEntries
import cn.guoyujie666.music.compose.core.setting.removeSyncAddress
import cn.guoyujie666.music.compose.ui.theme.LxMusicTheme
import kotlinx.coroutines.runBlocking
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
class ServerSyncSettingsUiTest {
    @get:Rule val ui = createComposeRule()

    @Test fun onlyVerifiedAddressIsRecordedAndHistoryCanBeRemoved() {
        val model = mutableStateOf(AppSetting())
        ui.setContent {
            LxMusicTheme(false) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    ServerSyncSettingsContent(model.value, verifyAddress = { it.host == "10.0.0.55" }) { block -> model.value = model.value.block() }
                }
            }
        }
        val ip = ui.onNode(hasText("IP 地址") and hasSetTextAction())
        val port = ui.onNode(hasText("端口号") and hasSetTextAction())
        ui.onNodeWithText("保存地址").assertDoesNotExist()
        ui.onNodeWithText("暂无记录").assertExists()
        ip.performTextReplacement("10.0.0.55")
        port.performTextReplacement("23332")
        ui.runOnIdle { assertEquals("", model.value.syncHistory) }
        ui.onNodeWithText("启用同步").performClick()
        ui.waitUntil(5000) { model.value.syncHistory == "http://10.0.0.55:23332" }
        ui.runOnIdle { assertTrue(model.value.syncEnable) }
        ip.performTextReplacement("192.168.1.80")
        port.performTextReplacement("8088")
        ui.waitForIdle()
        ui.runOnIdle { assertEquals("http://10.0.0.55:23332", model.value.syncHistory) }
        ui.onNodeWithText("http://10.0.0.55:23332").performScrollTo().performClick()
        ui.waitForIdle()
        ui.runOnIdle {
            assertEquals("10.0.0.55", model.value.syncIpAddress)
            assertEquals("23332", model.value.syncPort)
        }
        ui.onNodeWithContentDescription("删除历史地址 http://10.0.0.55:23332").performScrollTo().performClick()
        ui.runOnIdle {
            assertEquals("", model.value.syncHistory)
            assertEquals("10.0.0.55", model.value.syncIpAddress)
        }
    }

    @Test fun intentionalAddressHistorySurvivesReloadAndUnrelatedPreferences() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = SettingsManager(context)
        val original = manager.getSettings()
        try {
            manager.restoreSettings(AppSetting())
            assertEquals("", manager.getSettings().syncHistory)
            manager.transformSettings { saveServerSyncAddress("10.0.0.55", "23332") }
            manager.transformSettings { saveServerSyncAddress("10.0.0.56", "8088") }
            manager.transformSettings { copy(volume = 0.5f) }
            val restored = SettingsManager(context).getSettings()
            assertEquals(listOf("http://10.0.0.56:8088", "http://10.0.0.55:23332"), syncHistoryEntries(restored.syncHistory))
            assertEquals("10.0.0.56", restored.syncIpAddress)
            assertEquals("8088", restored.syncPort)
            assertEquals(0.5f, restored.volume, 0.001f)
            manager.transformSettings { copy(syncHistory = removeSyncAddress(syncHistory, "http://10.0.0.56:8088")) }
            assertEquals(listOf("http://10.0.0.55:23332"), syncHistoryEntries(SettingsManager(context).getSettings().syncHistory))
            assertEquals("10.0.0.56", manager.getSettings().syncIpAddress)
        } finally {
            manager.restoreSettings(original)
        }
    }
}
