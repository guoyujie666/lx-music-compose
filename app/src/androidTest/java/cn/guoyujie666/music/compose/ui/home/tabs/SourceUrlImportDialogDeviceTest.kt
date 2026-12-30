package cn.guoyujie666.music.compose.ui.home.tabs

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import cn.guoyujie666.music.compose.core.userapi.UserApiUrlImportState
import cn.guoyujie666.music.compose.ui.theme.LxMusicTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

// The native dialog IME requires an actual Android window; Robolectric cannot settle it.
class SourceUrlImportDialogDeviceTest {
    @get:Rule val ui = createComposeRule()

    @Test fun separateImportDialogKeepsAddressOnFailureAndBlocksDuplicateActions() {
        val status = mutableStateOf<UserApiUrlImportState>(UserApiUrlImportState.Idle)
        var submitted = ""
        var attempts = 0
        val open = mutableStateOf(false)
        ui.setContent {
            LxMusicTheme(false) {
                Box {
                    TextButton(onClick = { open.value = true }) { Text("打开导入窗口") }
                    if (open.value) SourceUrlImportDialog(status.value, {
                        submitted = it
                        attempts++
                        status.value = UserApiUrlImportState.Loading
                    }, { open.value = false })
                }
            }
        }
        ui.onNodeWithText("打开导入窗口").performClick()
        ui.onNodeWithText("导入", substring = false).assertIsNotEnabled()
        ui.onNode(hasSetTextAction()).performTextInput("https://example.invalid/test.js")
        ui.onNodeWithText("导入", substring = false).performClick()
        ui.onNodeWithText("正在导入音源…").assertIsDisplayed()
        ui.onNodeWithText("导入", substring = false).assertIsNotEnabled()
        ui.onNodeWithText("取消").assertIsNotEnabled()
        ui.runOnIdle { status.value = UserApiUrlImportState.Failed("下载失败") }
        ui.onNodeWithText("下载失败").assertIsDisplayed()
        ui.onNodeWithText("https://example.invalid/test.js").assertIsDisplayed()
        ui.onNodeWithText("重试").performClick()
        assertEquals(2, attempts)
        assertEquals("https://example.invalid/test.js", submitted)
    }

}
