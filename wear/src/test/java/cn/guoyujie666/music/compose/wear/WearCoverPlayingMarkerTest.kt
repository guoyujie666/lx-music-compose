package cn.guoyujie666.music.compose.wear

import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.wear.compose.material3.Text
import cn.guoyujie666.music.compose.core.model.*
import cn.guoyujie666.music.compose.wear.library.WearLibraryUiState
import cn.guoyujie666.music.compose.wear.library.WearPlaylistSummary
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
class WearCoverPlayingMarkerTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    private val first = MusicInfo("duplicate", "Duplicate", "Artist", KnownSources.WY,
        meta = MusicInfoMetaOnline("123", ""))
    private val second = MusicInfo("other", "Other", "Artist", KnownSources.WY,
        meta = MusicInfoMetaOnline("456", ""))

    @Test fun exactQueueOrderAndActualIndexResolveOnlyOneDuplicate() {
        val unavailable = MusicInfo.local("bad-local", "Not playable", "Artist")
        val songs = listOf(first, unavailable, second, first)
        val queue = listOf(first, second, first).map { it.toWearTrack() }
        assertEquals(3, coverFlowPlayingIndex(songs, first.id, queue, 2, first))
        assertEquals(0, coverFlowPlayingIndex(songs, first.id, queue, 0, first))
        assertNull(coverFlowPlayingIndex(songs, first.id, queue, 1, first))
        assertNull(coverFlowPlayingIndex(songs, first.id, listOf(queue[2], queue[0], queue[1]), 0, first))
        assertNull(coverFlowPlayingIndex(songs, first.id, emptyList(), null, first))
        val differentSource = first.copy(source = KnownSources.KW)
        assertEquals(1, coverFlowPlayingIndex(listOf(first, differentSource), first.id, emptyList(), null, differentSource))
    }

    @Test fun browsingAndPlayerChangesAreIndependentAndPausedMarkerRetainsState() {
        val songs = listOf(first, second, first)
        val queue = songs.map { it.toWearTrack() }
        val index = mutableStateOf(2)
        val playing = mutableStateOf(true)
        val library = WearLibraryUiState(
            playlists = listOf(WearPlaylistSummary("test", "Test list", songs.size, false)),
            songsByListId = mapOf("test" to songs),
        )
        ui.setContent {
            WearMusicScaffold(isWatch = true) {
                WearPlaylistFlowPages(
                    library = library, currentMediaId = songs[index.value].id, canPlay = true,
                    routeVisible = true, playbackQueue = queue, currentQueueIndex = index.value,
                    currentOnlineSong = songs[index.value], isPlaying = playing.value,
                    onPlay = { _, _, _, _, _ -> error("Browsing must not start playback") },
                    onDetails = {},
                    lists = { choose ->
                        Box(Modifier.fillMaxSize().clickable { choose("test") }) { Text("Open test list") }
                    },
                )
            }
        }
        val marker = ui.onNodeWithTag("wear-flow-play-marker", useUnmergedTree = true)
        val title = ui.onNodeWithTag("wear-flow-title")
        val covers = ui.onNodeWithTag("wear-flow-covers")
        ui.onNodeWithText("Open test list").performClick()
        marker.assertExists()
        title.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Playing"))
        ui.onNodeWithTag("wear-flow-card-1").performClick()
        ui.onNodeWithText("Other").assertIsDisplayed()
        marker.assertDoesNotExist()
        ui.onNodeWithTag("wear-flow-card-0").performClick()
        ui.onNodeWithText("Duplicate").assertIsDisplayed()
        marker.assertDoesNotExist()
        ui.runOnIdle { index.value = 0 }
        marker.assertExists()
        ui.runOnIdle { playing.value = false }
        marker.assertExists()
        title.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Paused"))
        ui.runOnIdle { index.value = 1 }
        ui.onNodeWithText("Duplicate").assertIsDisplayed()
        marker.assertDoesNotExist()
    }
}
