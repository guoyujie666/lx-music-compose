package cn.guoyujie666.music.compose.ui.playdetail

import android.app.Application
import androidx.activity.findViewTreeOnBackPressedDispatcherOwner
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.lifecycle.viewModelScope
import cn.guoyujie666.music.compose.core.lyric.LyricLine
import cn.guoyujie666.music.compose.core.model.*
import cn.guoyujie666.music.compose.core.music.SongCommentsState
import cn.guoyujie666.music.compose.core.player.*
import cn.guoyujie666.music.compose.core.setting.SettingsManager
import cn.guoyujie666.music.compose.ui.home.viewmodel.PlayerViewModel
import cn.guoyujie666.music.compose.ui.i18n.Strings
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w393dp-h873dp-notround-port-mdpi", application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PlayDetailQueueSmokeTest {
    @get:Rule val ui = createComposeRule()

    private fun dialogBack() {
        val root = (ui.onNodeWithTag("playbackQueueList").fetchSemanticsNode().root as ViewRootForTest).view
        val owner = requireNotNull(root.findViewTreeOnBackPressedDispatcherOwner()) {
            "The sheet must have its own AndroidX Back dispatcher"
        }
        ui.runOnUiThread { owner.onBackPressedDispatcher.onBackPressed() }
        ui.waitForIdle()
    }

    @Test fun actualDetailOpensQueueRemovesOnlyQueueItemAndReturns() {
        val currentSong = MusicInfo.local("now", "Fixture current song", "Fixture artist")
        val nextSong = MusicInfo.local("later", "Fixture later song", "Fixture artist")
        val current = PlaybackQueueEntry(1, currentSong)
        val next = PlaybackQueueEntry(2, nextSong)
        val snapshot = MutableStateFlow(PlaybackQueueSnapshot(listOf(next), listOf(current), current))
        val player = mockk<PlayerController>()
        val settings = mockk<SettingsManager>()
        every { settings.settingsFlow } returns MutableStateFlow(AppSetting())
        every { player.currentMusicInfo } returns MutableStateFlow<PlayMusicInfo?>(PlayMusicInfo(currentSong, "fixture"))
        every { player.playbackQueue } returns snapshot
        every { player.currentQuality } returns MutableStateFlow<String?>(null)
        every { player.isPlaying } returns MutableStateFlow(false)
        every { player.isLoading } returns MutableStateFlow(false)
        every { player.sleepTimer } returns MutableStateFlow<SleepTimerState>(SleepTimerState.Off)
        every { player.sleepTimerPreferences } returns MutableStateFlow(SleepTimerPreferences())
        every { player.progress } returns MutableStateFlow(PlaybackProgress())
        every { player.volume } returns MutableStateFlow(1f)
        every { player.playbackRate } returns MutableStateFlow(1f)
        every { player.togglePlayMethod } returns MutableStateFlow(MusicToggleModes.LIST_LOOP)
        every { player.status } returns MutableStateFlow(PlayerStatus())
        every { player.playInfo } returns MutableStateFlow(PlayInfo())
        every { player.defaultListVersion } returns MutableStateFlow(0L)
        every { player.lyricLines } returns MutableStateFlow(emptyList<LyricLine>())
        every { player.comments } returns MutableStateFlow(SongCommentsState())
        every { player.lyricPlaybackSpeed() } returns 0f
        every { player.lyricPlaybackPosition() } returns 0L
        every { player.removeQueueEntry(next.key) } answers {
            snapshot.value = snapshot.value.copy(later = emptyList())
            true
        }

        val viewModel = PlayerViewModel(player, settings)
        var outerBackCount = 0
        var queueBack: (() -> Unit)? = null
        try {
            ui.setContent {
                MaterialTheme {
                    PlayDetailScreen(
                        viewModel = viewModel,
                        onBack = { outerBackCount++ },
                        onQueueBackActionChange = { queueBack = it },
                    )
                }
            }
            val media = ui.onNodeWithTag("playerDetailMedia")
            media.assertIsDisplayed().performTouchInput {
                swipe(start = Offset(center.x, height * .85f), end = Offset(center.x, height * .08f), durationMillis = 280)
            }
            ui.onNodeWithText(Strings.get("playback_queue")).assertIsDisplayed()
            ui.onNode(isDialog()).assertExists()
            val sheet = ui.onNodeWithTag("playbackQueueSheet", useUnmergedTree = true).fetchSemanticsNode()
            val host = (sheet.root as ViewRootForTest).view
            assertTrue("the queue is a partial-height modal, not a replacement detail page",
                sheet.boundsInRoot.height < host.height * .85f)
            ui.runOnIdle { assertNotNull(queueBack) }
            ui.onNodeWithText(Strings.get("play_later")).assertIsDisplayed()
            val nextRow = ui.onNodeWithTag("queueRow:2", useUnmergedTree = true)
            nextRow.performTouchInput { longClick() }
            ui.onNodeWithText(Strings.get("playback_queue_sorting")).assertIsDisplayed()
            ui.onNodeWithTag("queueDragHandle:2", useUnmergedTree = true).assertIsDisplayed()
            dialogBack()
            ui.onNodeWithText(Strings.get("playback_queue")).assertIsDisplayed()
            ui.onNodeWithTag("queueDragHandle:2", useUnmergedTree = true).assertDoesNotExist()
            nextRow.performTouchInput { swipeLeft(durationMillis = 250) }
            ui.onNodeWithText(Strings.get("play_later")).assertDoesNotExist()
            verify(exactly = 1) { player.removeQueueEntry(next.key) }
            verify(exactly = 0) { player.removeFromDefaultList(any()); player.onListSongsRemoved(any(), any()) }
            dialogBack()
            ui.onNodeWithTag("playbackQueueList").assertDoesNotExist()
            media.assertIsDisplayed()
            ui.runOnIdle {
                assertNull(queueBack)
                assertEquals(0, outerBackCount)
            }
        } finally {
            viewModel.viewModelScope.cancel()
        }
    }
}
