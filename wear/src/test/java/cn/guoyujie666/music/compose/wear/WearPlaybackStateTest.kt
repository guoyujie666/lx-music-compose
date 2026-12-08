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
}
