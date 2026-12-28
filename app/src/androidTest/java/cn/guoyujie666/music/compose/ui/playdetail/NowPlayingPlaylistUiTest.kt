package cn.guoyujie666.music.compose.ui.playdetail

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.songlist.UserSongList
import cn.guoyujie666.music.compose.ui.common.AddToPlaylistDialog
import cn.guoyujie666.music.compose.ui.i18n.Strings
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class NowPlayingPlaylistUiTest {
    @get:Rule val ui = createComposeRule()

    private val songA = MusicInfo("a", "Song A", "Singer", "wy")
    private val songB = MusicInfo("b", "Song B", "Singer", "wy")

    @Test fun opensPickerForCapturedSongAndDisablesExistingDestination() {
        var current by mutableStateOf(songA)
        var snapshot by mutableStateOf<MusicInfo?>(null)
        var added: Pair<String, MusicInfo>? = null
        ui.setContent {
            MaterialTheme {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, 1.3f)) {
                    Box(Modifier.width(280.dp)) {
                        AddCurrentToPlaylistButton(onClick = { snapshot = current })
                    }
                    snapshot?.let { song ->
                        AddToPlaylistDialog(
                            song = song,
                            userLists = listOf(UserSongList("custom", "My List")),
                            songCounts = mapOf("love" to 2),
                            alreadyAddedListIds = setOf("love"),
                            showSongName = true,
                            onDismiss = { snapshot = null },
                            onAddToList = { added = it to song; snapshot = null },
                            onCreateList = {},
                        )
                    }
                }
            }
        }
        ui.onNodeWithContentDescription(Strings.get("now_playing_add_to_playlist")).assertIsDisplayed().performClick()
        ui.onNodeWithText("Song A").assertIsDisplayed()
        ui.onNodeWithText(Strings.get("playlist_already_added")).assertIsDisplayed()
        ui.onNodeWithText(Strings.get("my_favorites")).assertIsNotEnabled()
        ui.runOnIdle { current = songB }
        ui.onNodeWithText("Song A").assertIsDisplayed()
        ui.onNodeWithText("My List").assertIsDisplayed().performClick()
        ui.runOnIdle { assertEquals("custom" to songA, added) }
        ui.onNodeWithText("Song A").assertDoesNotExist()
    }
}
