package cn.guoyujie666.music.compose.wear.sync

import cn.guoyujie666.music.compose.core.model.KnownSources
import cn.guoyujie666.music.compose.wearsync.RemotePlaybackState
import cn.guoyujie666.music.compose.wearsync.RemoteTrackSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RemoteLyricsTest {
    @Test fun phoneTrackUsesItsOwnProviderIdIncludingLegacySnapshots() {
        val track = RemoteTrackSnapshot(mediaId = "wy_42", source = "wy", title = "Song")
        assertEquals("42", track.lyricSong()?.meta?.songId)
        assertEquals("abc", track.copy(lyricId = "abc").lyricSong()?.meta?.songId)
        assertNull(track.copy(source = KnownSources.LOCAL).lyricSong())
        assertNull(RemoteTrackSnapshot().lyricSong())
    }

    @Test fun delayedPollCannotUndoBackwardSeekOrRestartItsClock() {
        val poll = RemotePlaybackState(positionMs = 30_000, isPlaying = true, updatedAtMs = 100)
        val seek = poll.copy(positionMs = 2_000, playbackSpeed = 1.5f, updatedAtMs = 200)
        val state = WearSyncUiState().withRemotePlayback(seek, 400).withRemotePlayback(poll, 500)
        val playback = state.remotePlayback.toWearPlaybackState(state.remoteSampleTimeMs)
        assertEquals(2_000L, playback.positionMs)
        assertEquals(400L, playback.remoteSampleTimeMs)
        assertEquals(1.5f, playback.playbackSpeed, 0f)
    }
}
