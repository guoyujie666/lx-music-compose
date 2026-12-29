package cn.guoyujie666.music.compose.core.player

import android.app.Application
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.PlayMusicInfo
import cn.guoyujie666.music.compose.core.songlist.UserSongList
import cn.guoyujie666.music.compose.ui.home.viewmodel.PlayerViewModel
import cn.guoyujie666.music.compose.ui.home.viewmodel.UserListViewModel
import cn.guoyujie666.music.compose.ui.playdetail.NowPlayingPlaylistDialog
import cn.guoyujie666.music.compose.ui.theme.LxMusicTheme
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w393dp-h873dp-notround-port-mdpi", application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NowPlayingPlaylistPickerUiTest {
    @get:Rule val ui = createComposeRule()

    @Test fun inAppPickerSavesTheRequestedSongEvenAfterPlaybackChanges() {
        val first = MusicInfo.local("first", "Selected song", "Artist", filePath = "/first.mp3")
        val second = MusicInfo.local("second", "Next song", "Artist", filePath = "/second.mp3")
        val destination = UserSongList("chosen", "Fixture playlist")
        val current = MutableStateFlow<PlayMusicInfo?>(PlayMusicInfo(first, "default"))
        val player = mockk<PlayerViewModel>(relaxed = true)
        every { player.currentMusicInfo } returns current
        every { player.defaultListVersion } returns MutableStateFlow(0L)
        every { player.getDefaultList() } returns emptyList()
        val library = mockk<UserListViewModel>(relaxed = true)
        every { library.userLists } returns MutableStateFlow(listOf(destination))
        every { library.songsVersion } returns MutableStateFlow(0L)
        every { library.getSongs(any()) } returns emptyList()
        every { library.addSong(destination.id, first) } returns true

        var dismissed = 0
        ui.setContent {
            LxMusicTheme(darkTheme = false) {
                NowPlayingPlaylistDialog(first, player, onDismiss = { dismissed++ }, library = library)
            }
        }
        ui.onNodeWithText("Selected song").assertIsDisplayed()
        ui.runOnIdle { current.value = PlayMusicInfo(second, "default") }
        ui.onNodeWithText("Selected song").assertIsDisplayed()
        ui.onNodeWithText("Next song").assertDoesNotExist()
        ui.onNodeWithText("Fixture playlist").performClick()
        ui.runOnIdle {
            verify(exactly = 1) { library.addSong(destination.id, first) }
            verify(exactly = 0) { library.addSong(any(), second) }
            verify(exactly = 0) { player.addToDefaultList(any()) }
            assertEquals(1, dismissed)
        }
    }

}
