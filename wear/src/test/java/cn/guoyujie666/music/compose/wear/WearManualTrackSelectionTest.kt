package cn.guoyujie666.music.compose.wear

import androidx.media3.common.Player
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WearManualTrackSelectionTest {
    private class RecordingPlayer(
        val available: Boolean = true,
        val initialState: Int = Player.STATE_READY,
        var playing: Boolean = false,
    ) {
        val calls = mutableListOf<String>()
        val player = Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, method, _ ->
            when (method.name) {
                "hasNextMediaItem", "hasPreviousMediaItem" -> available
                "getPlaybackState" -> initialState
                "seekToNextMediaItem", "seekToPreviousMediaItem", "prepare", "seekToDefaultPosition" -> {
                    calls.add(method.name)
                    null
                }
                "play" -> {
                    calls.add(method.name)
                    playing = true
                    null
                }
                else -> error("Unexpected player call: ${method.name}")
            }
        } as Player
    }

    @Test fun manualNextResumesPausedPlayer() {
        val fixture = RecordingPlayer()
        fixture.player.skipTrackAndPlay(next = true)
        assertEquals(listOf("seekToNextMediaItem", "play"), fixture.calls)
        assertTrue(fixture.playing)
    }

    @Test fun manualPreviousResumesPausedPlayer() {
        val fixture = RecordingPlayer()
        fixture.player.skipTrackAndPlay(next = false)
        assertEquals(listOf("seekToPreviousMediaItem", "play"), fixture.calls)
        assertTrue(fixture.playing)
    }

    @Test fun unavailableNavigationDoesNotResumeCurrentTrack() {
        for (next in listOf(false, true)) {
            val fixture = RecordingPlayer(available = false)
            fixture.player.skipTrackAndPlay(next)
            assertTrue(fixture.calls.isEmpty())
            assertFalse(fixture.playing)
        }
    }

    @Test fun idleAfterSelectionPreparesBeforePlaying() {
        val fixture = RecordingPlayer(initialState = Player.STATE_IDLE)
        fixture.player.skipTrackAndPlay(next = true)
        assertEquals(listOf("seekToNextMediaItem", "prepare", "play"), fixture.calls)
        assertTrue(fixture.playing)
    }

    @Test fun alreadyPlayingStillSwitchesTrack() {
        val fixture = RecordingPlayer(playing = true)
        fixture.player.skipTrackAndPlay(next = false)
        assertEquals(listOf("seekToPreviousMediaItem", "play"), fixture.calls)
        assertTrue(fixture.playing)
    }
}
