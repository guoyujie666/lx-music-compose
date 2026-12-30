package cn.guoyujie666.music.compose.wear.userapi

import android.app.Application
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import cn.guoyujie666.music.compose.core.model.UserApiUpdateAlert
import cn.guoyujie666.music.compose.core.userapi.UserApiUrlImportState
import cn.guoyujie666.music.compose.wear.WearMusicScaffold
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "zh-rCN-w240dp-h300dp-notround-xhdpi", application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WearUserApiLinkUiTest {
    @get:Rule val ui = createComposeRule()

    @Test fun updateDialogOnlyShowsOriginalLinkForEligibleSource() {
        val alert = mutableStateOf(UserApiUpdateAlert("测试音源", "已有新版本", null))
        var clicks = 0
        ui.setContent {
            WearMusicScaffold(isWatch = true) {
                WearUserApiScreen(
                    uiState = WearUserApiUiState(updateAlert = alert.value),
                    onImportFromFile = {}, onImportFromUrl = {}, onSelectSource = {},
                    onDeleteSource = {}, onReleaseEngine = {}, onDismissUpdateAlert = {},
                    onTryOriginalLinkUpdate = { clicks++; alert.value = alert.value.copy(isUpdating = true) },
                )
            }
        }
        ui.onNodeWithText("尝试原链接更新").assertDoesNotExist()
        ui.runOnIdle { alert.value = alert.value.copy(apiId = "linked", canUpdateFromOriginalUrl = true) }
        ui.onNodeWithText("尝试原链接更新").performScrollTo().performClick()
        ui.onNodeWithText("尝试原链接更新").assertIsNotEnabled()
        ui.onNodeWithText("正在原链接更新…").assertExists()
        assertEquals(1, clicks)
    }

    @Test fun urlImportDialogShowsLoadingAndRetainsInputOnFailure() {
        val state = mutableStateOf(UserApiUrlImportState.Idle as UserApiUrlImportState)
        var attempts = 0
        var submitted = ""
        ui.setContent {
            WearMusicScaffold(isWatch = true) {
                WearUserApiScreen(
                    uiState = WearUserApiUiState(urlImportState = state.value, isImporting = state.value == UserApiUrlImportState.Loading),
                    onImportFromFile = {},
                    onImportFromUrl = { url -> submitted = url; attempts++; state.value = UserApiUrlImportState.Loading },
                    onSelectSource = {}, onDeleteSource = {}, onReleaseEngine = {}, onDismissUpdateAlert = {},
                    onClearUrlImportState = { if (state.value != UserApiUrlImportState.Loading) state.value = UserApiUrlImportState.Idle },
                )
            }
        }
        ui.onNodeWithContentDescription("URL 导入").performClick()
        ui.onNode(hasSetTextAction()).performTextInput("https://example.invalid/source.js")
        ui.onNodeWithContentDescription("确定").performClick()
        ui.onNodeWithText("正在导入音源…").assertExists()
        ui.onNodeWithContentDescription("确定").assertDoesNotExist()
        ui.runOnIdle { state.value = UserApiUrlImportState.Failed("链接无效") }
        ui.onNodeWithText("链接无效").assertExists()
        ui.onNodeWithContentDescription("确定").performClick()
        assertEquals(2, attempts)
        assertEquals("https://example.invalid/source.js", submitted)
        ui.runOnIdle { state.value = UserApiUrlImportState.Success }
        ui.onNode(hasSetTextAction()).assertDoesNotExist()
    }
}
