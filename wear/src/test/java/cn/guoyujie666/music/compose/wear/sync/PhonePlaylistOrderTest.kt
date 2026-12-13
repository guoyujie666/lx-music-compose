package cn.guoyujie666.music.compose.wear.sync

import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.MusicInfoMetaOnline
import cn.guoyujie666.music.compose.wearsync.SyncMergeStrategy
import org.junit.Assert.assertEquals
import org.junit.Test

class PhonePlaylistOrderTest {
    private fun song(id: String) = MusicInfo("kg_$id", id, "Artist", "kg", meta = MusicInfoMetaOnline(songId = id, albumName = ""))
    private val watch = listOf("x", "b", "a", "y").map(::song)
    private val phone = listOf("a", "c", "b").map(::song)

    @Test fun pullReplacesStale160SongSnapshotWithAll177EntriesInPhoneOrder() {
        val incoming = List(177) { song((it % 160).toString()) }
        val stale = incoming.take(160).reversed()
        for (mode in SyncMergeStrategy.entries) {
            assertEquals(incoming, songsInPhoneOrder(incoming, stale, mode))
        }
    }

    @Test fun mergeReordersExistingSongsAndPreservesExtrasOnRepeatedPulls() {
        val merged = songsInPhoneOrder(phone, watch, SyncMergeStrategy.Merge)
        assertEquals(phone + listOf(song("x"), song("y")), merged)
        assertEquals(merged, songsInPhoneOrder(phone, merged, SyncMergeStrategy.Merge))
        assertEquals(watch, songsInPhoneOrder(emptyList(), watch, SyncMergeStrategy.Merge))
    }

    @Test fun overwriteMirrorsPhoneIncludingAnEmptyPlaylist() {
        assertEquals(phone, songsInPhoneOrder(phone, watch, SyncMergeStrategy.Overwrite))
        assertEquals(emptyList<MusicInfo>(), songsInPhoneOrder(emptyList(), watch, SyncMergeStrategy.Overwrite))
    }
}
