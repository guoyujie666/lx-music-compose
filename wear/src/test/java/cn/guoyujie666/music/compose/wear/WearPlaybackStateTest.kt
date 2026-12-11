package cn.guoyujie666.music.compose.wear

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WearPlaybackStateTest {
    private val track = WearTrack("Blue Hour", "LX Sessions")

    @Test fun hidesProgressWithoutTrackOrPositiveDuration() {
        assertNull(WearPlaybackState(durationMs = 180_000).progress)
        assertNull(WearPlaybackState(currentTrack = track, durationMs = 0).progress)
        assertNull(WearPlaybackState(currentTrack = track, durationMs = -1).progress)
    }

    @Test fun clampsInvalidPositionsToIndicatorRange() {
        val playback = WearPlaybackState(currentTrack = track, durationMs = 200_000)
        assertEquals(0f, playback.copy(positionMs = -100).progress)
        assertEquals(0.25f, playback.copy(positionMs = 50_000).progress)
        assertEquals(1f, playback.copy(positionMs = 201_000).progress)
    }

    @Test fun cyclesThroughAllFivePlayModesAndParsesFallback() {
        val cycle = listOf(
            WearPlayMode.ListLoop,
            WearPlayMode.SingleLoop,
            WearPlayMode.ListOrder,
            WearPlayMode.Random,
            WearPlayMode.StopAfterTrack,
        )
        cycle.forEachIndexed { index, mode ->
            assertEquals(cycle[(index + 1) % cycle.size], mode.next())
            assertEquals(mode, parseWearPlayMode(mode.name))
        }
        assertEquals(WearPlayMode.ListLoop, parseWearPlayMode("unknown"))
        assertEquals(WearPlayMode.ListLoop, parseWearPlayMode(null))
    }

    @Test fun formatsDurationsAndSleepCountdown() {
        assertEquals("01:27", formatDurationMmSs(87_000L))
        assertEquals("00:00", formatDurationMmSs(-500L))
        assertEquals("14:05", formatSleepRemaining(845L))
        assertEquals("1:05:09", formatSleepRemaining(3909L))
    }
}
