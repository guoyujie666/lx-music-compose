package cn.guoyujie666.music.compose.wear

import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.wear.compose.material3.Text
import cn.guoyujie666.music.compose.wear.settings.WearPlayerCrownMode
import cn.guoyujie666.music.compose.wearsync.PlaybackTarget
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
class WearNowPlayingCrownTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val mode = mutableStateOf(WearPlayerCrownMode.AudioVolume)
    private val active = mutableStateOf(true)
    private val remoteVolume = mutableStateOf(40)
    private val pending = mutableStateOf(false)
    private val playback = mutableStateOf(WearPlaybackState(
        currentTrack = WearTrack("Song", "Artist", mediaId = "track"),
        currentMediaId = "track", isReady = true, isPlaying = false,
        durationMs = 120_000L, positionMs = 40_000L,
    ))
    private val actions = mutableListOf<WearPlaybackAction>()
    private val volumes = mutableListOf<Int>()

    private fun show() = ui.setContent {
        WearMusicScaffold(isWatch = true) {
            NowPlayingCrownLayer(active.value, mode.value, true, remoteVolume.value,
                { volumes += it; remoteVolume.value = it }, playback.value,
                if (pending.value) null else { action: WearPlaybackAction -> actions.add(action); Unit },
            ) { Text("Media") }
        }
    }

    @Test fun defaultVolumeCrownShowsTransientArcAndRouteDepartureRemovesIt() {
        show()
        val crown = ui.onNodeWithTag("wear-nowplaying-crown")
        val arc = ui.onNodeWithTag("wear-nowplaying-volume-indicator")
        arc.assertDoesNotExist()
        crown.performRotaryScrollInput { rotateToScrollVertically(145f) }
        ui.mainClock.advanceTimeBy(200L)
        arc.assertExists()
        // Continuous input keeps the visible indicator alive.
        ui.mainClock.advanceTimeBy(500L)
        crown.performRotaryScrollInput { rotateToScrollVertically(145f) }
        ui.mainClock.advanceTimeBy(600L)
        arc.assertExists()
        ui.runOnIdle {
            assertTrue(volumes.isNotEmpty())
            assertTrue(volumes.all { it % 5 == 0 })
            assertTrue(actions.isEmpty())
            active.value = false
        }
        crown.assertDoesNotExist()
        arc.assertDoesNotExist()
        ui.runOnIdle { active.value = true }
        crown.assertExists()
        arc.assertDoesNotExist()
    }

    @Test fun progressHasNoVolumeArcSeeksInBoundedFiveSecondStepsAndCannotSeekPending() {
        mode.value = WearPlayerCrownMode.SeekProgress
        show()
        val crown = ui.onNodeWithTag("wear-nowplaying-crown")
        crown.performRotaryScrollInput { rotateToScrollVertically(145f) }
        ui.mainClock.advanceTimeBy(700L)
        ui.onNodeWithTag("wear-nowplaying-volume-indicator").assertDoesNotExist()
        ui.runOnIdle {
            assertTrue(actions.isNotEmpty())
            assertTrue(actions.all { it is WearPlaybackAction.SeekTo })
            val target = (actions.last() as WearPlaybackAction.SeekTo).positionMs
            assertTrue(target in 45_000L..55_000L && target % 5_000L == 0L)
            assertTrue(volumes.isEmpty())
            pending.value = true
        }
        crown.assertDoesNotExist()
        ui.runOnIdle { mode.value = WearPlayerCrownMode.AudioVolume }
        crown.assertExists() // Pending blocks progress, not volume.
    }

    private fun showRealPlayer(target: PlaybackTarget) {
        ui.setContent {
            WearMusicScaffold(isWatch = true, playback = playback.value) {
                NowPlayingScreen(
                    playback = playback.value,
                    onPlaybackAction = { action ->
                        actions.add(action)
                        if (action is WearPlaybackAction.SeekTo) {
                            // Simulate temporary unknown duration from the controller
                            // during a real seek. Keep paused unless already playing.
                            playback.value = playback.value.copy(
                                positionMs = action.positionMs,
                                durationMs = 0L,
                                isBuffering = true,
                            )
                        }
                    },
                    onOpenMore = {}, onOpenVolume = {}, onOpenLibrary = {},
                    playerCrownMode = WearPlayerCrownMode.SeekProgress,
                    playerCrownActive = true, playbackTarget = target,
                )
            }
        }
    }

    @Test fun pausedLocalPlayerKeepsTitleArtistAndAllowsConsecutiveSeeksDuringBuffering() {
        showRealPlayer(PlaybackTarget.Watch)
        val crown = ui.onNodeWithTag("wear-nowplaying-crown")
        crown.performRotaryScrollInput { rotateToScrollVertically(145f) }
        ui.mainClock.advanceTimeBy(700L)
        ui.onNodeWithText("Song").assertIsDisplayed()
        ui.onNodeWithText("Artist").assertIsDisplayed()
        var firstTarget = 0L
        ui.runOnIdle {
            assertTrue(playback.value.isBuffering)
            assertEquals(0L, playback.value.durationMs)
            assertFalse(playback.value.isPlaying)
            firstTarget = (actions.last() as WearPlaybackAction.SeekTo).positionMs
        }
        crown.performRotaryScrollInput { rotateToScrollVertically(145f) }
        ui.mainClock.advanceTimeBy(700L)
        ui.onNodeWithText("Song").assertIsDisplayed()
        ui.onNodeWithText("Artist").assertIsDisplayed()
        ui.runOnIdle {
            assertTrue(actions.all { it is WearPlaybackAction.SeekTo })
            assertTrue((actions.last() as WearPlaybackAction.SeekTo).positionMs > firstTarget)
            assertFalse(playback.value.isPlaying)
            playback.value = playback.value.copy(currentQueueIndex = 2, durationMs = 0L)
        }
        // Same media ID in a different queue slot is not the same seek session.
        crown.assertDoesNotExist()
        ui.onNodeWithText("Song").assertIsDisplayed()
    }

    @Test fun remotePlayerKeepsMetadataWhileSeekingAndDoesNotInheritDurationOnTrackChange() {
        playback.value = playback.value.copy(currentQueueIndex = 0, isPlaying = true)
        showRealPlayer(PlaybackTarget.Phone)
        val crown = ui.onNodeWithTag("wear-nowplaying-crown")
        crown.performRotaryScrollInput { rotateToScrollVertically(145f) }
        ui.mainClock.advanceTimeBy(700L)
        ui.onNodeWithText("Song").assertIsDisplayed()
        ui.onNodeWithText("Artist").assertIsDisplayed()
        crown.assertExists()
        ui.runOnIdle {
            assertTrue(playback.value.isBuffering)
            assertTrue(playback.value.isPlaying)
            playback.value = playback.value.copy(
                currentTrack = WearTrack("Next song", "Next artist", mediaId = "next"),
                currentMediaId = "next", currentQueueIndex = 1,
                positionMs = 0L, durationMs = 0L,
            )
        }
        ui.onNodeWithText("Next song").assertIsDisplayed()
        ui.onNodeWithText("Next artist").assertIsDisplayed()
        ui.onNodeWithText("Song").assertDoesNotExist()
        crown.assertDoesNotExist()
        var count = 0
        ui.runOnIdle { count = actions.size; playback.value = playback.value.copy(durationMs = 90_000L) }
        ui.mainClock.advanceTimeBy(2_000L)
        ui.runOnIdle { assertEquals(count, actions.size) }
        crown.assertExists()
        crown.performRotaryScrollInput { rotateToScrollVertically(145f) }
        ui.mainClock.advanceTimeBy(700L)
        ui.runOnIdle {
            val next = (actions.last() as WearPlaybackAction.SeekTo).positionMs
            assertTrue(next in 5_000L..15_000L)
        }
    }

    @Test fun seekStepsClampAtFinalPartialSegment() {
        assertEquals(3, playerCrownSeekSteps(12_001))
        assertEquals(12_001L, playerCrownSeekPosition(3, 12_001))
        assertEquals(0L, playerCrownSeekPosition(-1, 12_001))
        assertEquals(5_000L, playerCrownSeekPosition(1, 12_001))
    }
}
