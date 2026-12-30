package cn.guoyujie666.music.compose.wear

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.guoyujie666.music.compose.core.update.REPOSITORY
import cn.guoyujie666.music.compose.wear.settings.WearAboutScreen
import cn.guoyujie666.music.compose.core.update.ReleaseUpdate
import cn.guoyujie666.music.compose.core.update.UpdateChannel
import cn.guoyujie666.music.compose.wear.settings.WearUpdateScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "zh-rCN-w192dp-h240dp-notround-xhdpi")
class WearUpdateUiTest {
    @get:Rule val compose = createComposeRule()
    private val opened = mutableListOf<String>()
    private val handler = object : UriHandler {
        override fun openUri(uri: String) { opened += uri }
    }

    private fun tap(label: String) {
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(label))
        compose.onNodeWithText(label).performClick()
    }

    @Test fun updateCheckStaysInAppAndRepositoryOpensGitHub() {
        var checking = false
        compose.setContent {
            CompositionLocalProvider(LocalUriHandler provides handler) {
                WearMusicScaffold(isWatch = true) {
                    WearAboutScreen(BuildConfig.VERSION_NAME, onCheckUpdates = { checking = true })
                }
            }
        }
        tap("项目仓库")
        tap("检查更新")
        assertEquals(listOf(REPOSITORY), opened)
        assertTrue(checking)
    }

    @Test fun retryViaProxyShowsNotesAndBothDownloadSourcesInApp() {
        val calls = mutableListOf<Boolean>()
        val url = "$REPOSITORY/releases/download/v3/LX-Wear-universal.apk"
        compose.setContent {
            CompositionLocalProvider(LocalUriHandler provides handler) {
                WearMusicScaffold(isWatch = true) {
                    WearUpdateScreen { viaProxy ->
                        calls += viaProxy
                        if (!viaProxy) error("network")
                        ReleaseUpdate.Available("2.0.2", "优化歌词", url, 100005)
                    }
                }
            }
        }
        tap("通过 GH-Proxy 重试")
        compose.onNodeWithText("发现新版本 2.0.2").assertExists()
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("优化歌词"))
        assertEquals(listOf(false, true), calls)
        assertTrue(opened.isEmpty())
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("直连下载"))
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("GH-Proxy 下载"))
        assertTrue(opened.isEmpty())
    }

    @Test fun noBrowserFallsBackToScanDialog() {
        val unavailable = object : UriHandler {
            override fun openUri(uri: String) { throw IllegalArgumentException("no browser") }
        }
        compose.setContent {
            CompositionLocalProvider(LocalUriHandler provides unavailable) {
                WearMusicScaffold(isWatch = true) {
                    WearAboutScreen(BuildConfig.VERSION_NAME, onCheckUpdates = {})
                }
            }
        }
        tap("项目仓库")
        compose.onNodeWithText("用手机扫码打开").assertExists()
    }

    @Test fun autoCheckToggleAndTestConfirmationAreAccessible() {
        var enabled = true
        compose.setContent {
            WearMusicScaffold(isWatch = true) {
                WearAboutScreen(
                    versionName = BuildConfig.VERSION_NAME,
                    onCheckUpdates = {},
                    autoCheck = true,
                    onAutoCheckChange = { enabled = it },
                )
            }
        }
        tap("自动检查更新")
        assertEquals(false, enabled)
        tap("崩溃测试")
        compose.onNodeWithText("将触发真实崩溃并打开堆栈页，播放会中断。").assertExists()
    }

    @Test fun aboutScreenExposesBothUpdateChannels() {
        var chosen = UpdateChannel.Stable
        compose.setContent {
            WearMusicScaffold(isWatch = true) {
                WearAboutScreen(BuildConfig.VERSION_NAME, onCheckUpdates = {},
                    channel = UpdateChannel.Stable, onChannelChange = { chosen = it })
            }
        }
        tap("CI 构建")
        assertEquals(UpdateChannel.Ci, chosen)
        tap("正式版")
        assertEquals(UpdateChannel.Stable, chosen)
    }

    @Test fun automaticPromptReusesResultAndCanBeDismissed() {
        var dismissed = false
        compose.setContent {
            WearMusicScaffold(isWatch = true) {
                WearUpdateScreen(
                    initial = ReleaseUpdate.Available("3", "notes", REPOSITORY, 100007),
                    onDismiss = { dismissed = true },
                ) { error("already checked") }
            }
        }
        compose.onNodeWithText("发现新版本 3").assertExists()
        tap("稍后再说")
        assertTrue(dismissed)
    }
}
