package cn.guoyujie666.music.compose.wear

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.guoyujie666.music.compose.core.player.SleepTimerState
import cn.guoyujie666.music.compose.wear.sync.WearSyncUiState
import cn.guoyujie666.music.compose.wearsync.PlaybackTarget
import cn.guoyujie666.music.compose.wearsync.RemotePlaybackState
import cn.guoyujie666.music.compose.wearsync.RemoteTrackSnapshot
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en-rUS-w227dp-h227dp-round-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class WearSeekSpeedNavigationTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val localActions = mutableListOf<WearPlaybackAction>()
    private val remoteActions = mutableListOf<WearPlaybackAction>()

    private fun mount(remote: Boolean) {
        val local = WearPlaybackState(currentTrack = WearTrack("Local", "Artist", mediaId = "local"),
            currentMediaId = "local", isReady = true, isMediaReady = true, durationMs = 120_000L, positionMs = 30_000L,
            sleepTimer = SleepTimerState.CountingDown(90L))
        val sync = if (remote) WearSyncUiState(target = PlaybackTarget.Phone,
            remotePlayback = RemotePlaybackState(currentTrack = RemoteTrackSnapshot(mediaId = "remote", title = "Remote", artist = "Artist", source = "wy"),
                durationMs = 180_000L, positionMs = 30_000L)) else WearSyncUiState()
        ui.setContent {
            WearMusicApp(playback = local, onPlaybackAction = { localActions.add(it) },
                localLibrary = WearLocalLibraryState.PermissionRequired, onRefreshLibrary = {},
                onRequestLibraryAccess = {}, onPlayLocalTracks = { _, _, _ -> false },
                phase5State = WearPhase5State(sync),
                phase5Callbacks = WearPhase5Callbacks(onRemotePlaybackAction = { remoteActions.add(it) }))
        }
    }

    private fun openSeekSpeed() {
        ui.onNodeWithContentDescription("More options").performClick()
        ui.onNodeWithTag("wear-player-options").assertExists()
        ui.onNode(hasScrollToIndexAction() and hasAnyAncestor(hasTestTag("wear-player-options")))
            .performScrollToNode(hasText("Seek & speed"))
        ui.onNodeWithText("Seek & speed").performClick()
        ui.onNodeWithTag("wear-seek-speed").assertExists()
    }

    private fun seekForward() {
        ui.onNode(hasScrollToIndexAction() and hasAnyAncestor(hasTestTag("wear-seek-speed")))
            .performScrollToNode(hasContentDescription("+10s"))
        ui.onNodeWithContentDescription("+10s").performClick()
    }

    private fun back() = ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }

    @Test fun movedEntriesAreAbsentFromBrowseAndBackReturnsToMore() {
        mount(false)
        openSeekSpeed()
        seekForward()
        ui.runOnIdle { assertEquals(listOf(WearPlaybackAction.SeekBy(10_000L)), localActions) }
        back()
        ui.onNodeWithTag("wear-player-options").assertExists()
        val more = ui.onNode(hasScrollToIndexAction() and hasAnyAncestor(hasTestTag("wear-player-options")))
        more.performScrollToNode(hasText("Sleep timer"))
        ui.onNodeWithText("Remaining 01:30").assertExists()
        ui.onNodeWithText("Sleep timer").performClick()
        ui.onNodeWithTag("wear-sleep-timer").assertExists()
        val timerList = ui.onNode(hasScrollToIndexAction() and hasAnyAncestor(hasTestTag("wear-sleep-timer")))
        timerList.performTouchInput { swipeUp() }
        ui.onNodeWithText("Cancel timer").performClick()
        ui.runOnIdle { assertEquals(listOf(WearPlaybackAction.SeekBy(10_000L), WearPlaybackAction.CancelSleepTimer), localActions) }
        back()
        ui.onNodeWithTag("wear-player-options").assertExists()
        back()
        ui.onNodeWithContentDescription("More options").assertExists()
        ui.onNodeWithTag("wear-current-song-pages").performTouchInput { swipeRight(startX = width * .2f, endX = width * .8f) }
        ui.onNodeWithTag("wear-browse-home").assertExists()
        val browse = ui.onNode(hasScrollToIndexAction() and hasAnyAncestor(hasTestTag("wear-browse-home")))
        browse.assertExists()
        assertTrue(runCatching { browse.performScrollToNode(hasText("Seek & speed")) }.isFailure)
        assertTrue(runCatching { browse.performScrollToNode(hasText("Sleep timer")) }.isFailure)
    }

    @Test fun movedEntryStillDispatchesToPhoneWhenRemote() {
        mount(true)
        openSeekSpeed()
        seekForward()
        ui.runOnIdle {
            assertEquals(listOf(WearPlaybackAction.SeekBy(10_000L)), remoteActions)
            assertTrue(localActions.isEmpty())
        }
    }
}
