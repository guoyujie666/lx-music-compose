package cn.guoyujie666.music.compose.ui.home.tabs

import android.app.Application
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import cn.guoyujie666.music.compose.UserApiUpdateDialog
import cn.guoyujie666.music.compose.core.model.UserApiUpdateAlert
import cn.guoyujie666.music.compose.ui.theme.LxMusicTheme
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
class UserApiLinkImportUiTest {
    @get:Rule val ui = createComposeRule()

    @Test fun originalLinkButtonOnlyAppearsForEligibleUpdateAlerts() {
        val alert = mutableStateOf(UserApiUpdateAlert("Test source", "New version", "https://example.invalid/notice"))
        var attempts = 0
        ui.setContent {
            LxMusicTheme(false) {
                UserApiUpdateDialog(alert.value, {
                    attempts++
                    alert.value = alert.value.copy(isUpdating = true)
                }, {}, {})
            }
        }
        ui.onNodeWithText("尝试原链接更新").assertDoesNotExist()
        ui.onNodeWithText("更新", substring = false).assertIsDisplayed()
        ui.runOnIdle { alert.value = alert.value.copy(apiId = "test", canUpdateFromOriginalUrl = true) }
        ui.onNodeWithText("尝试原链接更新").performClick()
        ui.onNodeWithText("正在原链接更新…").assertIsDisplayed()
        ui.onNodeWithText("尝试原链接更新").assertIsNotEnabled()
        ui.onNodeWithText("关闭").assertIsNotEnabled()
        ui.runOnIdle { alert.value = alert.value.copy(isUpdating = false, updateAttemptMessage = "原链接更新失败，已保留原音源") }
        ui.onNodeWithText("原链接更新失败，已保留原音源").assertIsDisplayed()
        ui.onNodeWithText("尝试原链接更新").assertIsEnabled()
        ui.runOnIdle { alert.value = alert.value.copy(isError = true) }
        ui.onNodeWithText("尝试原链接更新").assertDoesNotExist()
        assertEquals(1, attempts)
    }
}
