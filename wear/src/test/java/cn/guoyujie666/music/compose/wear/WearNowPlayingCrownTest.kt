package cn.guoyujie666.music.compose.wear

import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.wear.compose.material3.Text
import cn.guoyujie666.music.compose.wear.settings.WearPlayerCrownMode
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

    @Test fun seekStepsClampAtFinalPartialSegment() {
        assertEquals(3, playerCrownSeekSteps(12_001))
        assertEquals(12_001L, playerCrownSeekPosition(3, 12_001))
        assertEquals(0L, playerCrownSeekPosition(-1, 12_001))
        assertEquals(5_000L, playerCrownSeekPosition(1, 12_001))
    }
}
