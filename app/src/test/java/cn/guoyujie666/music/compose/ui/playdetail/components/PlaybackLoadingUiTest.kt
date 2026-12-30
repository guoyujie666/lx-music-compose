package cn.guoyujie666.music.compose.ui.playdetail.components

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.PlaybackProgress
import cn.guoyujie666.music.compose.ui.common.MiniPlayer
import cn.guoyujie666.music.compose.ui.i18n.Strings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w393dp-h873dp-notround-port-mdpi", application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PlaybackLoadingUiTest {
    @get:Rule val ui = createComposeRule()

    @Test fun bothTimelinesBecomeNativeIndeterminateAndRestoreTheirSeekActionWithoutLayoutJump() {
        val loading = mutableStateOf(false)
        val progress = mutableStateOf(PlaybackProgress(maxPlayTime = 120_000, progress = .25f))
        val miniSeekAllowed = mutableStateOf(true)
        val scrub = mutableStateOf<Float?>(null)
        val seeks = mutableListOf<Long>()
        ui.setContent {
            MaterialTheme {
                Column(Modifier.fillMaxWidth()) {
                    MiniPlayer(
                        song = MusicInfo(id = "fixture", name = "Fixture track", singer = "Artist", source = "wy"),
                        progress = progress.value,
                        isPlaying = false,
                        isLoading = loading.value,
                        lyricLines = emptyList(),
                        positionProvider = { 0L },
                        allowSeek = miniSeekAllowed.value,
                        onPlayPause = {},
                        onNext = {},
                        onSeek = { seeks += it },
                        onOpen = {},
                        modifier = Modifier.testTag("mini"),
                    )
                    PlaybackSeekBar(
                        progress = progress.value,
                        isPlaying = false,
                        isLoading = loading.value,
                        scrubFraction = scrub,
                        onSeek = { seeks += it },
                        modifier = Modifier.fillMaxWidth().testTag("detail"),
                    )
                }
            }
        }
        fun timeline(parent: String) = ui.onNode(
            hasContentDescription(Strings.get("playback_position")) and hasAnyAncestor(hasTestTag(parent)),
        )
        val mini = ui.onNodeWithTag("mini")
        val detail = ui.onNodeWithTag("detail")
        val miniBounds = mini.fetchSemanticsNode().boundsInRoot
        val detailBounds = detail.fetchSemanticsNode().boundsInRoot
        val setProgress = SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress)
        timeline("mini").assert(setProgress)
        timeline("detail").assert(setProgress)
        ui.runOnIdle {
            scrub.value = .8f
            loading.value = true
        }
        val indeterminate = SemanticsMatcher.expectValue(
            SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo.Indeterminate,
        )
        for (parent in listOf("mini", "detail")) {
            timeline(parent).assert(indeterminate).assert(!setProgress).performTouchInput { click(center) }
        }
        assertEquals(miniBounds, mini.fetchSemanticsNode().boundsInRoot)
        assertEquals(detailBounds, detail.fetchSemanticsNode().boundsInRoot)
        ui.runOnIdle {
            assertNull(scrub.value)
            assertEquals(emptyList<Long>(), seeks)
            // A track without duration metadata still needs to show the loader.
            progress.value = PlaybackProgress()
        }
        timeline("mini").assert(indeterminate)
        timeline("detail").assert(indeterminate)
        ui.runOnIdle {
            progress.value = PlaybackProgress(maxPlayTime = 120_000, progress = .25f)
            loading.value = false
        }
        for (parent in listOf("mini", "detail")) {
            timeline(parent).assert(setProgress)
                .performSemanticsAction(SemanticsActions.SetProgress) { it(.75f) }
        }
        ui.runOnIdle {
            assertEquals(listOf(90_000L, 90_000L), seeks)
            miniSeekAllowed.value = false
        }
        timeline("mini").assert(!setProgress)
    }
}
