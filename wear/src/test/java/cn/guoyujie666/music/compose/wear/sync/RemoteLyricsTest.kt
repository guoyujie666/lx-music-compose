package cn.guoyujie666.music.compose.wear.sync

import cn.guoyujie666.music.compose.core.model.KnownSources
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.MusicInfoMetaOnline
import cn.guoyujie666.music.compose.core.model.canonicalizeSodaAlias
import cn.guoyujie666.music.compose.core.model.sodaSyncOrigin
import cn.guoyujie666.music.compose.wearsync.WearSyncCodec
import cn.guoyujie666.music.compose.wearsync.PingResponse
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

    @Test fun scopedSodaSnapshotPreservesProvenanceAndRejectsUnprovenAlias() {
        val raw = "9223372036854775801"
        val extra = mapOf("_lx_soda_api" to "fixture", "_lx_soda_alias" to "qs", "_lx_soda_song" to raw)
        val song = MusicInfo("qs_$raw", "Fixture", "", "qs", meta = MusicInfoMetaOnline(raw, "", extra = extra))
            .canonicalizeSodaAlias()
        val snapshot = RemoteTrackSnapshot(song.id, song.name, source = song.source, lyricId = raw,
            sodaOrigin = song.sodaSyncOrigin())
        val restored = WearSyncCodec.decode<RemoteTrackSnapshot>(WearSyncCodec.encode(snapshot)).lyricSong()
        assertEquals(song.id, restored?.id)
        assertEquals("sd", restored?.source)
        assertEquals(raw, restored?.meta?.songId)
        assertEquals(extra, restored?.sodaSyncOrigin())
        assertNull(snapshot.copy(sodaOrigin = emptyMap()).lyricSong())
        assertNull(RemoteTrackSnapshot("qs_$raw", "Unknown", source = "qs", lyricId = raw).lyricSong())
        assertEquals(raw, RemoteTrackSnapshot("sd_$raw", "Legacy", source = "sd", lyricId = raw).lyricSong()?.meta?.songId)
        // Older phone ping messages must never be treated as supporting alias routing.
        assertEquals(false, WearSyncCodec.decode<PingResponse>("""{"ok":true,"protocolVersion":1}""").sodaAliasRouting)
    }

    @Test fun builtInSodaSnapshotRetainsItsPlaybackNamespace() {
        val raw = "9223372036854775801"
        val song = MusicInfo("sd_$raw", "Synthetic", "", "sd",
            meta = MusicInfoMetaOnline(raw, "", extra = mapOf("_lx_soda_native" to "1")))
        val snapshot = RemoteTrackSnapshot(song.id, song.name, source = song.source, lyricId = raw,
            sodaOrigin = song.sodaSyncOrigin())
        val restored = WearSyncCodec.decode<RemoteTrackSnapshot>(WearSyncCodec.encode(snapshot)).lyricSong()
        assertEquals(song.id, restored?.id)
        assertEquals(mapOf("_lx_soda_native" to "1"), restored?.sodaSyncOrigin())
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
