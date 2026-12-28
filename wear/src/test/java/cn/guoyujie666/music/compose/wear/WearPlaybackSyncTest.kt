package cn.guoyujie666.music.compose.wear

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.guoyujie666.music.compose.core.model.ListIds
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.MusicInfoMetaOnline
import cn.guoyujie666.music.compose.wear.library.WearLibraryUiState
import cn.guoyujie666.music.compose.wear.library.WearPlaylistSummary
import cn.guoyujie666.music.compose.wear.sync.WearSyncUiState
import cn.guoyujie666.music.compose.wear.sync.toWearPlaybackState
import cn.guoyujie666.music.compose.wear.system.LxWearTileService
import cn.guoyujie666.music.compose.wear.userapi.WearResolveUrlResult
import cn.guoyujie666.music.compose.wearsync.PlaybackTarget
import cn.guoyujie666.music.compose.wearsync.RemotePlaybackState
import cn.guoyujie666.music.compose.wearsync.RemoteTrackSnapshot
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en-rUS-w227dp-h260dp-notround-xhdpi")
class WearPlaybackSyncTest {
    @get:Rule val ui = createComposeRule()
    private val tracks = listOf("First", "Second", "Third").mapIndexed { index, title ->
        WearTrack(title, "Band", mediaId = "wy_$index")
    }
    private val remote = tracks.map {
        RemoteTrackSnapshot(mediaId = it.mediaId!!, title = it.title, artist = it.artist, source = "wy")
    }
    private fun playing(index: Int) = WearPlaybackState(
        currentTrack = tracks[index], currentMediaId = tracks[index].mediaId,
        currentQueueIndex = index, queue = tracks, isPlaying = true, isReady = true,
    )
    private val playback = mutableStateOf(playing(0))
    private val sync = mutableStateOf(WearSyncUiState())
    private var favorite: MusicInfo? = null

    private fun showApp(library: WearLibraryUiState = WearLibraryUiState(), launch: String? = null) {
        ui.setContent {
            WearMusicApp(
                playback = playback.value, onPlaybackAction = {},
                localLibrary = WearLocalLibraryState.PermissionRequired,
                onRefreshLibrary = {}, onRequestLibraryAccess = {}, onPlayLocalTracks = { _, _, _ -> false },
                playlistState = library,
                playlistCallbacks = WearPlaylistCallbacks(onToggleLove = { favorite = it }),
                phase4State = WearPhase4State(tileLaunchTarget = launch),
                phase5State = WearPhase5State(sync.value),
            )
        }
    }

    private fun showDetails() {
        ui.onNodeWithTag("wear-current-song-pages").performTouchInput {
            swipeDown(startY = height * .25f, endY = height * .86f)
        }
        ui.onNodeWithTag("wear-song-detail").assertIsDisplayed()
        ui.onNode(hasScrollToIndexAction() and hasAnyAncestor(hasTestTag("wear-song-detail")))
            .performScrollToIndex(1)
    }

    @Test fun openPlaybackDetailsAndActionsFollowRapidChanges() {
        showApp()
        showDetails()
        ui.onNodeWithText("First").assertExists()
        playback.value = playing(1)
        ui.onNodeWithText("Second").assertExists()
        playback.value = playing(0)
        playback.value = playing(2)
        ui.onNodeWithText("Third").assertExists()
        ui.onNodeWithText("Second").assertDoesNotExist()
        ui.onNode(hasScrollToIndexAction() and hasAnyAncestor(hasTestTag("wear-song-detail")))
            .performScrollToNode(hasText("Favorite"))
        ui.onNodeWithText("Favorite").performClick()
        ui.runOnIdle { assertEquals("wy_2", favorite?.id) }
    }

    @Test fun phoneDetailsFollowPhoneInsteadOfLocalPlayback() {
        sync.value = WearSyncUiState(target = PlaybackTarget.Phone, remotePlayback = RemotePlaybackState(currentTrack = remote[1]))
        showApp()
        showDetails()
        ui.onNodeWithText("Second").assertExists()
        sync.value = sync.value.copy(remotePlayback = RemotePlaybackState(currentTrack = remote[2]))
        ui.onNodeWithText("Third").assertExists()
        sync.value = sync.value.copy(target = PlaybackTarget.Watch)
        ui.onNodeWithText("First").assertExists()
    }

    @Test fun queueMovesPlayingMarkerToTheNewRow() {
        ui.setContent {
            WearMusicScaffold(isWatch = true) {
                PlaybackQueueScreen(playback.value, onAction = {})
            }
        }
        val playingMarker = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Playing")
        ui.onNode(playingMarker and hasText("First")).assertExists()
        playback.value = playing(1)
        ui.onNode(playingMarker and hasText("Second")).assertExists()
        ui.onNode(playingMarker and hasText("First")).assertDoesNotExist()
        val last = WearTrack("Last", "Band", mediaId = "wy_54")
        val queue = tracks + List(51) { WearTrack("Track $it", "Band") } + last
        playback.value = playing(1).copy(
            queue = queue, currentTrack = last, currentMediaId = last.mediaId, currentQueueIndex = queue.lastIndex,
        )
        ui.onNode(playingMarker and hasText("Last")).assertIsDisplayed()
    }

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test fun playlistFollowsTargetButManuallyInspectedSongStaysSelected() {
        val songs = remote.mapIndexed { i, track ->
            MusicInfo(track.mediaId, track.title, track.artist, track.source, meta = MusicInfoMetaOnline("$i", "", null))
        }
        showApp(
            WearLibraryUiState(
                playlists = listOf(WearPlaylistSummary(ListIds.LOVE, "Favorites", songs.size, true)),
                songsByListId = mapOf(ListIds.LOVE to songs),
            ),
            LxWearTileService.TARGET_FAVORITES,
        )
        val marker = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Playing")
        ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("First"))
        ui.onNode(marker and hasText("First")).assertExists()
        sync.value = WearSyncUiState(target = PlaybackTarget.Phone,
            remotePlayback = RemotePlaybackState(currentTrack = remote[1], isPlaying = true))
        // Center the row below the header and playlist controls before swiping.
        ui.onNode(hasScrollToIndexAction()).performScrollToIndex(3)
        ui.onNode(marker and hasText("Second")).assertExists()
        ui.onNode(marker and hasText("First")).assertDoesNotExist()
        ui.mainClock.advanceTimeBy(650)
        val row = ui.onNodeWithText("Second").assertIsDisplayed()
        row.performTouchInput {
            down(centerRight.copy(x = width * 0.82f))
            repeat(12) { step ->
                moveTo(centerRight.copy(x = width * (0.82f - (step + 1) * 0.054f)), 32L)
            }
        }
        // Let the row follow the drag before lifting the finger at the two-action anchor.
        ui.mainClock.advanceTimeBy(120)
        ui.onRoot().performTouchInput {
            advanceEventTime(200)
            up()
        }
        ui.mainClock.advanceTimeBy(650)
        ui.onNodeWithContentDescription("Song details", useUnmergedTree = true)
            .assertIsDisplayed().performTouchInput { click() }
        ui.onNodeWithTag("wear-song-detail").assertIsDisplayed()
        sync.value = sync.value.copy(remotePlayback = RemotePlaybackState(currentTrack = remote[2]))
        ui.onNodeWithText("Second").assertExists()
        ui.onNodeWithText("Third").assertDoesNotExist()
    }

    @Test fun remoteQueueUsesTrackIdAndSupportsOlderPhones() {
        val snapshot = RemotePlaybackState(currentTrack = remote[2], queuePreview = remote)
        assertEquals(2, snapshot.toWearPlaybackState().currentQueueIndex)
        val old = snapshot.copy(queuePreview = emptyList()).toWearPlaybackState()
        assertEquals(old.currentTrack, old.queue.single())
        assertEquals("wy_2", old.currentOnlineSong?.id)
    }

    @Test fun switchingAudioSourcePreservesSelectedSongAndUsesNewUrl() {
        val selected = MusicInfo("wy_1", "Second", "Band", "wy", meta = MusicInfoMetaOnline("1", "", null))
        val alternative = selected.copy(id = "tx_9", source = "tx", name = "Alternative")
        val url = "https://example.com/resolved.mp3"
        val item = WearResolveUrlResult.Resolved(buildOnlineMediaItem(alternative, url), alternative, true)
            .queueItemFor(selected)
        assertEquals(selected.id, item.mediaId)
        assertEquals(selected, item.onlineSong())
        assertEquals(url, item.localConfiguration?.uri.toString())
    }
}
