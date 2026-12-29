package cn.guoyujie666.music.compose.wear

import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.guoyujie666.music.compose.core.model.KnownSources
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.MusicInfoMetaOnline
import cn.guoyujie666.music.compose.wear.discover.WearSearchUiState
import cn.guoyujie666.music.compose.wear.library.toWearTrack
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
class WearSearchImmediatePlaybackTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    @Test fun clickingSearchResultReturnsToPlayerWhileStreamStillPending() {
        val old = WearTrack("Old song", "Previous artist", mediaId = "old")
        val songs = List(2) { MusicInfo("search-$it", "Result song $it", "Result artist $it", KnownSources.WY,
            meta = MusicInfoMetaOnline("$it", "", null)) }
        val pending = mutableStateOf<WearCoverFlowPending?>(null)
        val submissions = mutableListOf<Pair<List<MusicInfo>, Int>>()
        val actions = mutableListOf<WearPlaybackAction>()
        var retries = 0
        ui.setContent {
            WearMusicApp(
                playback = WearPlaybackState(currentTrack = old, currentMediaId = old.mediaId,
                    isPlaying = true, isMediaReady = true, isReady = true),
                onPlaybackAction = { actions.add(it) },
                localLibrary = WearLocalLibraryState.PermissionRequired,
                onRefreshLibrary = {}, onRequestLibraryAccess = {},
                onPlayLocalTracks = { _, _, _ -> false },
                playlistCallbacks = WearPlaylistCallbacks(
                    onRetryCoverFlow = { retries++; pending.value = pending.value?.copy(loading = true, error = null) },
                    onCancelCoverFlow = { pending.value = null },
                ),
                phase3State = WearPhase3State(
                    search = WearSearchUiState(query = "fixture", searched = true, songResults = songs),
                    coverFlowPending = pending.value,
                ),
                phase3Callbacks = WearPhase3Callbacks(
                    onPlaySearchSong = { rows, index ->
                        submissions += rows to index
                        pending.value = WearCoverFlowPending(rows[index].toWearTrack(), loading = true, song = rows[index])
                    },
                ),
            )
        }
        ui.onNodeWithTag("wear-current-song-pages").performTouchInput { swipeRight(startX = width * .2f, endX = width * .8f) }
        ui.onNodeWithTag("wear-browse-home").assertExists()
        ui.onNode(hasScrollToIndexAction() and hasAnyAncestor(hasTestTag("wear-browse-home")))
            .performScrollToNode(hasText("Discover & search"))
        ui.onNodeWithText("Discover & search").performClick()
        ui.onNodeWithText("Search music").performClick()
        ui.onNodeWithTag("wear-search").assertExists()
        ui.onNode(hasScrollToIndexAction() and hasAnyAncestor(hasTestTag("wear-search")))
            .performScrollToNode(hasText("Result song 1"))
        ui.onNodeWithText("Result song 1").performClick()

        ui.onNodeWithTag("wear-search").assertDoesNotExist()
        ui.onNodeWithText("Result song 1").assertIsDisplayed()
        ui.onNodeWithText("Old song").assertDoesNotExist()
        ui.onNodeWithTag("wear-cover-flow-loading", useUnmergedTree = true).assertExists()
        ui.onNodeWithText("Loading…").assertDoesNotExist()
        ui.runOnIdle {
            assertEquals(listOf(songs to 1), submissions)
            assertTrue(actions.isEmpty())
            // Keep the fake resolver pending until this point, then fail.
            pending.value = pending.value?.copy(loading = false, error = "Failed")
        }
        ui.onNodeWithTag("wear-cover-flow-loading", useUnmergedTree = true).assertDoesNotExist()
        ui.onNodeWithText("Result song 1").assertIsDisplayed()
        ui.onNode(
            hasClickAction() and (hasTestTag("wear-cover-flow-pending-control") or
                hasAnyAncestor(hasTestTag("wear-cover-flow-pending-control"))),
            useUnmergedTree = true,
        ).performClick()
        ui.onNodeWithTag("wear-cover-flow-loading", useUnmergedTree = true).assertExists()
        ui.runOnIdle {
            assertEquals(1, retries)
            assertTrue(actions.isEmpty())
        }
    }
}
