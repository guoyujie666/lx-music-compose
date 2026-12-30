package cn.guoyujie666.music.compose.ui.home.tabs

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import cn.guoyujie666.music.compose.core.update.ReleaseUpdate
import cn.guoyujie666.music.compose.core.update.UpdateChannel
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class PhoneUpdateDialogUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun checksDirectlyBeforeProxyAndShowsNotesInApp() {
        val calls = mutableListOf<Boolean>()
        compose.setContent {
            MaterialTheme {
                PhoneUpdateDialog(check = { proxy ->
                    calls += proxy
                    if (proxy) ReleaseUpdate.Available("2.0.2", "修复返回手势", "https://example.com/test.apk", 100005)
                    else ReleaseUpdate.Failed
                }, onDismiss = {})
            }
        }
        compose.onNodeWithText("通过 GH-Proxy 重试").performClick()
        compose.onNodeWithText("发现新版本 2.0.2").assertExists()
        compose.onNodeWithText("修复返回手势", substring = true).assertExists()
        compose.onNodeWithText("直连下载").assertExists()
        compose.onNodeWithText("GH-Proxy 下载").assertExists()
        compose.runOnIdle { assertEquals(listOf(false, true), calls) }
    }

    @Test fun ciNoReleaseUsesCorrectChannel() {
        compose.setContent {
            MaterialTheme { PhoneUpdateDialog({ ReleaseUpdate.NoRelease }, {}, UpdateChannel.Ci) }
        }
        compose.onNodeWithText("暂无适用于本机的手机端 CI 构建。").assertExists()
    }

    @Test fun noReleaseIsDifferentFromUpToDate() {
        compose.setContent { MaterialTheme { PhoneUpdateDialog({ ReleaseUpdate.NoRelease }, {}) } }
        compose.onNodeWithText("暂无适用于本机的手机端正式版。").assertExists()
    }
}
