package cn.guoyujie666.music.compose.ui.playdetail

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.player.PlaybackQueueEntry
import cn.guoyujie666.music.compose.core.player.PlaybackQueueSnapshot
import cn.guoyujie666.music.compose.ui.i18n.Strings
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w800dp-h400dp-notround-land-mdpi", application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PlaybackQueueLandscapeTest {
    @get:Rule val ui = createComposeRule()

    @Test fun landscapeSheetHasBoundedHeightAndStillScrollsRealQueue() {
        val regular = (1L..30L).map { id ->
            PlaybackQueueEntry(id, MusicInfo.local("fixture:$id", "Song $id", "Fixture artist"))
        }
        ui.setContent {
            MaterialTheme {
                PlaybackQueueSheet(
                    snapshot = PlaybackQueueSnapshot(regular = regular, current = regular.first()),
                    onDismiss = {},
                    onPlay = { false },
                    onRemove = { false },
                )
            }
        }
        ui.onNodeWithText(Strings.get("playback_queue")).assertIsDisplayed()
        ui.onNode(isDialog()).assertExists()
        val sheet = ui.onNodeWithTag("playbackQueueSheet", useUnmergedTree = true).fetchSemanticsNode()
        val host = (sheet.root as ViewRootForTest).view
        assertTrue("expected landscape window", host.width > host.height)
        assertTrue("sheet must not fill the landscape screen: ${sheet.boundsInRoot.height}/${host.height}",
            sheet.boundsInRoot.height > host.height * .50f && sheet.boundsInRoot.height < host.height * .95f)
        val list = ui.onNodeWithTag("playbackQueueList").assertIsDisplayed()
        assertTrue("body must retain space below title and handle", list.fetchSemanticsNode().boundsInRoot.height > 80f)
        ui.onNodeWithText("Song 12").assertDoesNotExist()
        list.performScrollToIndex(12)
        ui.onNodeWithText("Song 12").assertIsDisplayed()
        ui.onNodeWithText(Strings.get("playback_queue")).assertIsDisplayed()
    }
}
