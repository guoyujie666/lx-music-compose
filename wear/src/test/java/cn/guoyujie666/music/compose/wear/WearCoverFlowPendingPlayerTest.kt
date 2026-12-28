package cn.guoyujie666.music.compose.wear

import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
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
class WearCoverFlowPendingPlayerTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    @Test fun pendingUsesChosenMetadataAndSameCentralGeometryOnRetry() {
        val old = WearTrack("Obsolete track", "Obsolete artist", mediaId = "old")
        val selected = WearTrack("Selected track", "Selected artist", mediaId = "selected")
        val pending = mutableStateOf<WearCoverFlowPending?>(WearCoverFlowPending(selected, loading = true))
        val actions = mutableListOf<WearPlaybackAction>()
        var retries = 0
        var cancellations = 0
        ui.setContent {
            WearMusicScaffold(isWatch = true) {
                NowPlayingScreen(
                    playback = WearPlaybackState(
                        currentTrack = old, canSkipNext = true, canSkipPrevious = true,
                        isPlaying = true, isBuffering = true, error = WearPlaybackError.ReadFailed,
                    ),
                    onPlaybackAction = actions::add,
                    onOpenMore = {},
                    onOpenVolume = {},
                    onOpenLibrary = {},
                    coverFlowPending = pending.value,
                    onRetryCoverFlow = { retries++ },
                    onCancelCoverFlow = { cancellations++; pending.value = null },
                )
            }
        }
        ui.onNodeWithText("Selected track").assertIsDisplayed()
        ui.onNodeWithText("Selected artist").assertIsDisplayed()
        ui.onNodeWithText("Obsolete track").assertDoesNotExist()
        ui.onNodeWithText("Track unavailable").assertDoesNotExist()
        ui.onNodeWithTag("wear-cover-flow-loading", useUnmergedTree = true).assertExists()
        val center = ui.onNodeWithTag("wear-cover-flow-pending-control", useUnmergedTree = true)
        val bounds = center.fetchSemanticsNode().boundsInRoot
        ui.runOnIdle { pending.value = WearCoverFlowPending(selected, loading = false, error = "Synthetic failure") }
        ui.onNodeWithTag("wear-cover-flow-loading", useUnmergedTree = true).assertDoesNotExist()
        ui.onNodeWithText("Selected track").assertIsDisplayed()
        assertEquals(bounds, center.fetchSemanticsNode().boundsInRoot)
        ui.onNode(
            hasClickAction() and (hasTestTag("wear-cover-flow-pending-control") or hasAnyAncestor(hasTestTag("wear-cover-flow-pending-control"))),
            useUnmergedTree = true,
        ).performClick()
        ui.runOnIdle {
            assertEquals(1, retries)
            assertTrue(actions.isEmpty())
        }
        ui.onNodeWithContentDescription("Cancel").performClick()
        ui.runOnIdle {
            assertEquals(1, cancellations)
            assertTrue(actions.isEmpty())
        }
        ui.onNodeWithContentDescription("More options").assertExists()
    }
}
