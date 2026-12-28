package cn.guoyujie666.music.compose.wear

import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.guoyujie666.music.compose.core.model.*
import cn.guoyujie666.music.compose.wear.library.toWearTrack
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
class WearCurrentSongDetailsTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val song = MusicInfo("song1", "Current song", "Test artist", KnownSources.KW,
        interval = "03:50", meta = MusicInfoMetaOnline("1", "Real album"))
    private fun playback(song: MusicInfo) = WearPlaybackState(
        currentTrack = song.toWearTrack(), currentOnlineSong = song, currentMediaId = song.id,
        currentQuality = KnownQualities.FLAC, durationMs = 230_000, isReady = true, isMediaReady = true,
    )
    private val now = mutableStateOf(playback(song))
    private val sync = mutableStateOf(WearSyncUiState())
    private val pending = mutableStateOf<WearCoverFlowPending?>(null)
    private val favorites = mutableListOf<MusicInfo>()
    private val actions = mutableListOf<WearPlaybackAction>()
    private var cancelled = 0
    private val pages get() = ui.onNodeWithTag("wear-current-song-pages")
    private val player get() = ui.onNodeWithContentDescription("More options")
    private val detail get() = ui.onNodeWithTag("wear-current-song-overview")
    private val detailList get() = ui.onNode(hasScrollToIndexAction() and hasAnyAncestor(hasTestTag("wear-song-detail")))
    private fun mount() = ui.setContent {
        WearMusicApp(
            playback = now.value, onPlaybackAction = { actions.add(it) },
            localLibrary = WearLocalLibraryState.PermissionRequired, onRefreshLibrary = {}, onRequestLibraryAccess = {},
            onPlayLocalTracks = { _, _, _ -> false },
            playlistCallbacks = WearPlaylistCallbacks(onToggleLove = { favorites.add(it) },
                onCancelCoverFlow = { cancelled++; pending.value = null }),
            phase3State = WearPhase3State(coverFlowPending = pending.value),
            phase5State = WearPhase5State(sync = sync.value),
        )
    }
    private fun down() = pages.performTouchInput { swipeDown(startY = height*.25f, endY = height*.86f) }
    private fun up() = pages.performTouchInput { swipeUp(startY = height*.84f, endY = height*.18f) }
    private fun back() = ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }

    @Test fun shortPullCancelsThenVerticalDetailAndReturnReuseRealPlayerAndActions() {
        mount()
        player.assertIsDisplayed()
        pages.performTouchInput {
            down(center); moveTo(center.copy(y = center.y + height*.10f), 250); advanceEventTime(400); up()
        }
        player.assertIsDisplayed()
        down()
        detail.assertIsDisplayed()
        ui.onNodeWithTag("wear-song-detail").assertIsDisplayed()
        detailList.performScrollToIndex(1)
        ui.onNodeWithText("Current song").assertExists()
        ui.onNodeWithText("Album: Real album").assertExists()
        ui.onNodeWithText("FLAC", substring = true).assertExists()
        ui.onNodeWithTag("wear-nowplaying-crown").assertDoesNotExist()

        // Ordinary upward scrolling must reveal actions rather than escape
        // the detail while its own list still has more content.
        up()
        detail.assertIsDisplayed()
        detailList.performScrollToNode(hasText("Favorite"))
        ui.onNodeWithText("Favorite").performClick()
        ui.runOnIdle { assertEquals(listOf(song), favorites); assertTrue(actions.isEmpty()) }
        detailList.performScrollToNode(hasText("Add to playlist"))
        ui.onNodeWithText("Add to playlist").performClick()
        ui.onNodeWithTag("wear-pick-playlist").assertIsDisplayed()
        back()
        detail.assertIsDisplayed()
        detailList.performScrollToNode(hasText("Switch quality"))
        ui.onNodeWithText("Switch quality").assertIsDisplayed()
        detailList.performScrollToIndex(8)
        up()
        player.assertIsDisplayed()
        ui.onNodeWithTag("wear-nowplaying-crown").assertExists()
        down(); detail.assertIsDisplayed()
        detailList.performScrollToIndex(0)
        ui.onNodeWithTag("wear-detail-back-player").performClick()
        player.assertIsDisplayed()
        down(); detail.assertIsDisplayed(); back(); player.assertIsDisplayed()
        // Original horizontal pager remains functional after vertical gestures.
        ui.onRoot().performTouchInput { swipeRight(startX = width*.3f, endX = width*.92f) }
        ui.onNodeWithTag("wear-browse-home").assertIsDisplayed()
    }

    @Test fun openDetailFollowsTrackButNoTrackReturnsToPlayerAndUnknownRemoteIsNotLocal() {
        mount(); down(); detail.assertIsDisplayed()
        ui.runOnIdle { now.value = playback(song.copy(id="song2",name="Changed track",
            meta=MusicInfoMetaOnline("2","Changed album"))) }
        detailList.performScrollToIndex(1)
        ui.onNodeWithText("Changed track").assertExists()
        ui.onNodeWithText("Album: Changed album").assertExists()
        ui.runOnIdle { now.value = WearPlaybackState(isReady=true) }
        player.assertIsDisplayed()
        down(); player.assertIsDisplayed()
        ui.runOnIdle {
            sync.value = WearSyncUiState(target = PlaybackTarget.Phone, remotePlayback =
                RemotePlaybackState(currentTrack = RemoteTrackSnapshot("phone-id","Phone song","Phone artist")))
        }
        down(); detail.assertIsDisplayed()
        ui.onNodeWithText("Phone song").assertIsDisplayed()
        ui.onNodeWithText("Phone remote", substring=true).assertIsDisplayed()
        ui.onNodeWithTag("wear-song-detail").assertDoesNotExist()
        ui.onNodeWithText("Favorite").assertDoesNotExist()
    }

    @Test fun pendingDetailsUseSelectedSongAndBackReturnsWithoutCancelingPreparation() {
        val selected = song.copy(id="new-song",name="Selected song",meta=MusicInfoMetaOnline("new","Selected album"))
        pending.value = WearCoverFlowPending(selected.toWearTrack(),loading=true,song=selected)
        mount(); down(); detail.assertIsDisplayed()
        ui.onNodeWithTag("wear-song-detail").assertIsDisplayed()
        detailList.performScrollToIndex(1)
        ui.onNodeWithText("Selected song").assertExists()
        ui.onNodeWithText("Album: Selected album").assertExists()
        ui.onNodeWithText("FLAC", substring=true).assertDoesNotExist()
        ui.onNodeWithText("Favorite").assertDoesNotExist()
        ui.onNodeWithText("Add to playlist").assertDoesNotExist()
        back()
        ui.onNodeWithTag("wear-cover-flow-loading", useUnmergedTree=true).assertExists()
        ui.runOnIdle { assertEquals(0,cancelled); assertNotNull(pending.value) }
        back()
        ui.runOnIdle { assertEquals(1,cancelled); assertNull(pending.value) }
    }
    @Test fun playerMoreMenuNoLongerDuplicatesSongDetails() {
        mount()
        player.performClick()
        val list = ui.onNode(hasScrollToIndexAction())
        list.performScrollToIndex(6)
        ui.onNodeWithText("Song details").assertDoesNotExist()
        back(); down()
        ui.onNodeWithTag("wear-song-detail").assertIsDisplayed()
    }
}
