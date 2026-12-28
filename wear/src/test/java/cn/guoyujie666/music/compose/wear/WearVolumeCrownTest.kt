package cn.guoyujie666.music.compose.wear

import android.content.Context
import android.media.AudioManager
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.guoyujie666.music.compose.wear.sync.PendingWearVolume
import cn.guoyujie666.music.compose.wear.sync.WearSyncUiState
import cn.guoyujie666.music.compose.wear.sync.withRemotePlayback
import cn.guoyujie666.music.compose.wearsync.RemotePlaybackState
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
class WearVolumeCrownTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    @Test fun partialDeltasAccumulateWithoutChangingVolumeAndReverseDoesNotJump() {
        val position = VolumeCrownPosition(maximum = 10, stride = 100f, initial = 4)
        val values = mutableListOf<Int>()
        repeat(9) { position.consume(5f, values::add) }
        assertTrue(values.isEmpty())
        position.consume(10f, values::add)
        assertEquals(listOf(5), values)
        position.synchronize(5)  // own screen echo preserves the offset
        position.consume(-10f, values::add)
        assertEquals(listOf(5, 4), values)
        position.consume(-10_000f, values::add)
        assertEquals(0, position.currentItemIndex)
        assertFalse(position.canScrollBackward)
        assertEquals(0f, position.consume(-100f, values::add), .001f)
        position.consume(10_000f, values::add)
        assertEquals(10, position.currentItemIndex)
        assertFalse(position.canScrollForward)
        assertEquals(0f, position.consume(100f, values::add), .001f)
        position.synchronize(3)
        assertEquals(3, position.currentItemIndex)
        assertEquals(0f, position.currentItemOffset, .001f)
    }

    @Test fun smallLocalCrownRotationChangesOnlyAFewActualMusicStreamSteps() {
        val audio = ui.activity.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val start = max / 2
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, start, 0)
        ui.setContent { WearMusicScaffold(isWatch = true) { PlayerVolumeScreen() } }
        ui.onNodeWithTag("wear-volume-output").assertIsDisplayed()
        val crown = ui.onNodeWithTag("wear-volume-crown")
        crown.performRotaryScrollInput { rotateToScrollVertically(145f) }
        ui.mainClock.advanceTimeBy(700)
        val up = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        assertTrue("Small rotation: $start -> $up/$max", up in (start + 1)..minOf(max, start + 3))
        crown.performRotaryScrollInput { rotateToScrollVertically(-145f) }
        ui.mainClock.advanceTimeBy(700)
        assertTrue(audio.getStreamVolume(AudioManager.STREAM_MUSIC) < up)
    }

    @Test fun remoteCrownUsesFivePercentDetentsAndDoesNotIssueMoreAtEndpoint() {
        val value = mutableIntStateOf(40)
        val requested = mutableListOf<Int>()
        ui.setContent {
            WearMusicScaffold(isWatch = true) {
                RemotePhoneVolumeScreen(value.intValue) { requested += it; value.intValue = it }
            }
        }
        val crown = ui.onNodeWithTag("wear-volume-crown")
        crown.performRotaryScrollInput { rotateToScrollVertically(145f) }
        ui.mainClock.advanceTimeBy(700)
        ui.runOnIdle {
            assertTrue("Remote after short spin: ${value.intValue}", value.intValue in 45..55)
            assertTrue(requested.all { it % 5 == 0 })
            value.intValue = 100
        }
        ui.waitForIdle()
        val count = requested.size
        crown.performRotaryScrollInput { rotateToScrollVertically(145f) }
        ui.mainClock.advanceTimeBy(700)
        ui.runOnIdle { assertEquals(count, requested.size) }
        crown.performRotaryScrollInput { rotateToScrollVertically(-145f) }
        ui.mainClock.advanceTimeBy(700)
        ui.runOnIdle { assertTrue(value.intValue in 85..95) }
    }

    @Test fun officialMediaVolumeButtonsStepPreciselyAndRemoteHasNoLocalOutputSwitcher() {
        val value = mutableIntStateOf(40)
        ui.setContent {
            WearMusicScaffold(isWatch = true) {
                RemotePhoneVolumeScreen(value.intValue) { value.intValue = it }
            }
        }
        ui.onNodeWithTag("wear-volume-output").assertDoesNotExist()
        val increase = ui.onNodeWithContentDescription("Increase Volume")
        val decrease = ui.onNodeWithContentDescription("Decrease Volume")
        increase.assertIsDisplayed().performClick()
        ui.runOnIdle { assertEquals(45, value.intValue) }
        decrease.assertIsDisplayed().performClick()
        ui.runOnIdle { assertEquals(40, value.intValue) }
        ui.onNodeWithTag("wear-volume-value").assertIsDisplayed()
        repeat(3) { increase.performClick() }
        ui.runOnIdle { assertEquals(55, value.intValue) }
        repeat(2) { decrease.performClick() }
        ui.runOnIdle { assertEquals(45, value.intValue) }
        ui.runOnIdle { value.intValue = 100 }
        increase.assertIsNotEnabled()
        decrease.performClick()
        ui.runOnIdle { assertEquals(95, value.intValue); value.intValue = 0 }
        decrease.assertIsNotEnabled()
        increase.performClick()
        ui.runOnIdle { assertEquals(5, value.intValue) }
    }

    @Test fun oldPlaybackSnapshotCannotUndoPendingRemoteVolume() {
        val state = WearSyncUiState(
            remotePlayback = RemotePlaybackState(volumePercent = 65, updatedAtMs = 100),
            pendingRemoteVolume = PendingWearVolume(1L, 65),
        )
        val olderVolume = RemotePlaybackState(volumePercent = 35, updatedAtMs = 110)
        val pending = state.withRemotePlayback(olderVolume, 120L)
        assertEquals(65, pending.remotePlayback.volumePercent)
        assertEquals(110L, pending.remotePlayback.updatedAtMs)
        val acknowledged = pending.copy(pendingRemoteVolume = null)
            .withRemotePlayback(olderVolume, 130)
        assertEquals(35, acknowledged.remotePlayback.volumePercent)
    }
}
