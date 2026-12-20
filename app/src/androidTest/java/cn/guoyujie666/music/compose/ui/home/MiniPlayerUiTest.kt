package cn.guoyujie666.music.compose.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.PlaybackProgress
import cn.guoyujie666.music.compose.ui.common.MiniPlayer
import cn.guoyujie666.music.compose.ui.i18n.Strings
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class MiniPlayerUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun transportAndDetailsHaveIndependentActionsAndSeekRespectsPreference() {
        var allowSeek by mutableStateOf(false)
        var playing by mutableStateOf(false)
        var opened = 0
        var skipped = 0
        var tapsBehindPlayer = 0
        val seeks = mutableListOf<Long>()

        compose.setContent {
            MaterialTheme {
                Box(Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxSize().clickable { tapsBehindPlayer++ })
                    MiniPlayer(
                        song = MusicInfo(id = "1", name = "Sample track", singer = "Sample artist", source = "wy"),
                        progress = PlaybackProgress(maxPlayTime = 120_000, progress = 0.1f),
                        isPlaying = playing,
                        lyricLines = listOf(cn.guoyujie666.music.compose.core.lyric.LyricLine(0L, "Sample lyric")),
                        positionProvider = { 0L },
                        allowSeek = allowSeek,
                        onPlayPause = { playing = !playing },
                        onNext = { skipped++ },
                        onSeek = { seeks += it },
                        onOpen = { opened++ },
                        modifier = Modifier.align(Alignment.BottomCenter).padding(horizontal = 12.dp).testTag("miniPlayer"),
                    )
                }
            }
        }

        compose.onNodeWithContentDescription(Strings.get("play")).performClick()
        compose.onNodeWithContentDescription(Strings.get("pause")).assertExists()
        compose.onNodeWithContentDescription(Strings.get("next_track")).performClick()
        compose.onNodeWithText("Sample lyric").assertExists()
        compose.onNodeWithText("Sample track - Sample artist").performClick()
        val timeline = compose.onNodeWithContentDescription(Strings.get("playback_position"))
        timeline.assert(!SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))
        val player = compose.onNodeWithTag("miniPlayer")
        val playerBounds = player.fetchSemanticsNode().boundsInRoot
        val bounds = timeline.fetchSemanticsNode().boundsInRoot
        val root = compose.onRoot()
        val center = bounds.center - root.fetchSemanticsNode().boundsInRoot.topLeft
        root.performTouchInput { click(center) }
        compose.runOnIdle { assertEquals(1, tapsBehindPlayer) }

        compose.runOnIdle { allowSeek = true }
        // Slider and the read-only track expose different semantics bounds. The row
        // must keep its center and the player's layout (including the cover) must stay put.
        assertEquals(playerBounds, player.fetchSemanticsNode().boundsInRoot)
        assertEquals(bounds.center.y, timeline.fetchSemanticsNode().boundsInRoot.center.y, 1f)
        timeline.performSemanticsAction(SemanticsActions.SetProgress) { it(0.75f) }
        compose.runOnIdle {
            assertEquals(1, opened)
            assertEquals(1, skipped)
            assertEquals(listOf(90_000L), seeks)
        }
    }
}
