package cn.guoyujie666.music.compose.ui.playdetail

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import cn.guoyujie666.music.compose.ui.i18n.Strings
import kotlinx.coroutines.launch
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class PlayerMediaSwitcherUiTest {
    @get:Rule val ui = createComposeRule()

    @Test fun mediaCanStillSwipeAndSwitchThroughAccessibilityActions() {
        ui.setContent {
            val pager = rememberPagerState { 2 }
            val scope = rememberCoroutineScope()
            MaterialTheme {
                PlayerMediaSwitcher(
                    pager,
                    onPageSelected = { page -> scope.launch { pager.animateScrollToPage(page) } },
                    modifier = Modifier.size(280.dp, 220.dp).testTag("media"),
                ) { page ->
                    Box(Modifier.size(280.dp, 220.dp), contentAlignment = Alignment.Center) {
                        Text(if (page == 0) "Cover page" else "Lyrics page")
                    }
                }
            }
        }
        val media = ui.onNodeWithTag("media")
        ui.onNodeWithText("Cover page").assertIsDisplayed()
        media.performTouchInput { swipeLeft() }
        ui.onNodeWithText("Lyrics page").assertIsDisplayed()
        val showCover = media.fetchSemanticsNode().config[SemanticsActions.CustomActions]
            .single { it.label == Strings.get("show_album_cover") }
        ui.runOnIdle { assertTrue(showCover.action()) }
        ui.onNodeWithText("Cover page").assertIsDisplayed()
        val showLyrics = media.fetchSemanticsNode().config[SemanticsActions.CustomActions]
            .single { it.label == Strings.get("show_lyrics") }
        ui.runOnIdle { assertTrue(showLyrics.action()) }
        ui.onNodeWithText("Lyrics page").assertIsDisplayed()
    }

    @Test fun noSongDisablesOnlyPlaylistActionAndKeepsLayoutCompact() {
        ui.setContent {
            MaterialTheme {
                PlayDetailHeader("Nothing playing", "Choose a song", {}, null) {}
            }
        }
        ui.onNodeWithContentDescription(Strings.get("now_playing_add_to_playlist"))
            .assertIsDisplayed().assertIsNotEnabled()
        ui.onNodeWithText(Strings.get("now_playing_add_to_playlist")).assertDoesNotExist()
        ui.onNodeWithContentDescription(Strings.get("show_lyrics")).assertDoesNotExist()
    }
}
