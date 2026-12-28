package cn.guoyujie666.music.compose.wear

import android.content.Context
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.guoyujie666.music.compose.core.setting.SettingsManager
import cn.guoyujie666.music.compose.wear.download.WearPlaybackCacheManager
import cn.guoyujie666.music.compose.wear.settings.WearPlaybackSettingsScreen
import cn.guoyujie666.music.compose.wear.settings.WearPlayerCrownMode
import cn.guoyujie666.music.compose.wear.settings.WearSettingsController
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "zh-rCN-w192dp-h240dp-notround-xhdpi")
class WearTrialSettingsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun trialPositionDefaultsToBottomAndPersistsBothChoices() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settings = SettingsManager(context)
        val controller = WearSettingsController(context, settings, WearPlaybackCacheManager(context, settings))
        compose.setContent {
            val state by controller.uiState.collectAsState()
            WearMusicScaffold(isWatch = true) {
                WearPlaybackSettingsScreen(
                    state, audioOffloadEnabled = false, onSelectQuality = {}, onToggleAudioOffload = {},
                    onToggleStartupAutoPlay = {}, onToggleSavePlayTime = {}, onToggleAutoSkipFailed = {},
                    onSelectTrialPosition = controller::setTrialSongsAtTop,
                )
            }
        }
        val list = compose.onNode(hasScrollToIndexAction())
        list.performScrollToNode(hasText("添加到底部"))
        compose.onNodeWithText("添加到底部").assertIsSelected()
        for (top in listOf(true, false)) {
            val label = if (top) "添加到顶部" else "添加到底部"
            list.performScrollToNode(hasText(label))
            compose.onNodeWithText(label).performClick()
            compose.waitUntil { controller.uiState.value.trialSongsAtTop == top }
            compose.onNodeWithText(label).assertIsSelected()
            assertEquals(if (top) "top" else "bottom", runBlocking { settings.getSettings().listAddMusicLocationType })
        }
    }
    @Test fun playerCrownChoiceDefaultsToVolumeAndPersistsAcrossControllerRecreation() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settings = SettingsManager(context)
        fun controller() = WearSettingsController(context, settings, WearPlaybackCacheManager(context, settings))
        val live = controller()
        assertEquals(WearPlayerCrownMode.AudioVolume, WearPlayerCrownMode.fromKey("unknown"))
        compose.setContent {
            val state by live.uiState.collectAsState()
            WearMusicScaffold(isWatch = true) {
                WearPlaybackSettingsScreen(
                    state, audioOffloadEnabled = false, onSelectQuality = {}, onToggleAudioOffload = {},
                    onToggleStartupAutoPlay = {}, onToggleSavePlayTime = {}, onToggleAutoSkipFailed = {},
                    onSelectTrialPosition = {}, onSetPlayerCrownMode = live::setPlayerCrownMode,
                )
            }
        }
        val list = compose.onNode(hasScrollToIndexAction())
        list.performScrollToNode(hasText("调节音量"))
        compose.onNodeWithText("调节音量").assertIsSelected()
        for (mode in WearPlayerCrownMode.entries.reversed()) {
            val name = if (mode == WearPlayerCrownMode.AudioVolume) "调节音量" else "调节播放进度"
            list.performScrollToNode(hasText(name))
            compose.onNodeWithText(name).performClick().assertIsSelected()
            assertEquals(mode, controller().uiState.value.playerCrownMode)
        }
    }
}
