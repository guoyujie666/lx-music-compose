package cn.guoyujie666.music.compose.core.player

import android.app.Application
import android.content.Context
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.core.app.ApplicationProvider
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.PlayMusicInfo
import cn.guoyujie666.music.compose.core.songlist.UserSongList
import cn.guoyujie666.music.compose.ui.home.viewmodel.PlayerViewModel
import cn.guoyujie666.music.compose.ui.home.viewmodel.UserListViewModel
import cn.guoyujie666.music.compose.ui.playdetail.NowPlayingPlaylistDialog
import cn.guoyujie666.music.compose.ui.theme.LxMusicTheme
import cn.guoyujie666.music.compose.ui.common.XiaomiPlaylistPopupGuide
import org.robolectric.shadows.ShadowBuild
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
class PhoneMediaPlaylistPickerUiTest {
    @get:Rule val ui = createComposeRule()

    @Test fun realPickerSavesTheRequestedSongEvenAfterPlaybackChanges() {
        val context = ApplicationProvider.getApplicationContext<Context>()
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

        val intent = requireNotNull(MediaPlaylistPickerAction.pickerIntent(context, first, fallback = false))
        val captured = requireNotNull(MediaPlaylistPickerAction.readSnapshot(intent))
        var dismissed = 0
        ui.setContent {
            LxMusicTheme(darkTheme = false) {
                NowPlayingPlaylistDialog(captured, player, onDismiss = { dismissed++ }, library = library)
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

    @Test fun realPermissionGuideDeclineIsPersistedAndDoesNotEnableBackgroundPopup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val popup = XiaomiBackgroundPlaylistPopup
        ShadowBuild.setManufacturer("Xiaomi")
        ShadowBuild.setBrand("Xiaomi")
        popup.setChoice(context, XiaomiBackgroundPlaylistPopup.Choice.UNASKED)
        var dismissed = false
        try {
            ui.setContent {
                LxMusicTheme(darkTheme = false) {
                    XiaomiPlaylistPopupGuide(onDismiss = { dismissed = true })
                }
            }
            ui.onNodeWithText("Open playlist selector in background").assertIsDisplayed()
            ui.onNodeWithText("Not now").performClick()
            ui.runOnIdle {
                assertTrue(dismissed)
                assertEquals(XiaomiBackgroundPlaylistPopup.Choice.DECLINED, popup.choice(context))
                assertFalse(popup.shouldOffer(context))
                assertFalse(popup.mayRequestBackgroundPopup(context))
            }
        } finally {
            popup.setChoice(context, XiaomiBackgroundPlaylistPopup.Choice.UNASKED)
        }
    }

}
