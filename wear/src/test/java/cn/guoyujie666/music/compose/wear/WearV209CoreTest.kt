package cn.guoyujie666.music.compose.wear

import cn.guoyujie666.music.compose.core.model.KnownQualities
import cn.guoyujie666.music.compose.core.model.KnownSources
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.MusicInfoMetaLocal
import cn.guoyujie666.music.compose.core.model.MusicInfoMetaOnline
import cn.guoyujie666.music.compose.wear.download.computeDownloadChunkRanges
import cn.guoyujie666.music.compose.wear.download.parseContentRangeTotal
import cn.guoyujie666.music.compose.wear.download.readChunkProgressMeta
import cn.guoyujie666.music.compose.wear.download.writeChunkProgressMeta
import cn.guoyujie666.music.compose.wear.library.resolveSongDetailQualityBadge
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class WearV209CoreTest {

    private val onlineSong = MusicInfo(
        id = "wy_12345",
        name = "Online Track",
        singer = "Artist",
        source = KnownSources.WY,
        meta = MusicInfoMetaOnline(songId = "12345", albumName = "Album"),
    )

    private val persistedOnline = PersistedWearTrack(
        mediaId = onlineSong.id,
        uri = "https://expired.cdn.example.com/song.mp3",
        title = onlineSong.name,
        artist = onlineSong.singer,
        onlineSong = onlineSong,
        streamQuality = KnownQualities._320K,
    )

    private val persistedLocal = PersistedWearTrack(
        mediaId = "content://media/external/audio/media/42",
        uri = "content://media/external/audio/media/42",
        title = "Local Track",
        artist = "Local Artist",
    )

    @Test
    fun offlineStartupStripsOnlineTracksAndDoesNotLocateStaleOnlineSong() {
        val state = PersistedWearPlaybackState(
            queue = listOf(persistedOnline, persistedLocal),
            currentIndex = 0,
            positionMs = 45_000L,
        )
        val restored = buildStartupRestoredQueue(
            restored = state,
            isNetworkAvailable = false,
            savePlayTime = true,
        )
        assertEquals(1, restored.items.size)
        assertEquals(persistedLocal.mediaId, restored.items.single().mediaId)
        assertEquals(0, restored.startIndex)
        assertEquals(0L, restored.startPositionMs)
        assertFalse(restored.shouldAutoPrepare)
        assertTrue(restored.filteredOfflineOnlineTracks)
    }

    @Test
    fun offlineStartupWithOnlyOnlineTracksYieldsEmptyQueue() {
        val state = PersistedWearPlaybackState(
            queue = listOf(persistedOnline),
            currentIndex = 0,
            positionMs = 12_000L,
        )
        val restored = buildStartupRestoredQueue(
            restored = state,
            isNetworkAvailable = false,
            savePlayTime = true,
        )
        assertTrue(restored.items.isEmpty())
        assertFalse(restored.shouldAutoPrepare)
        assertTrue(restored.filteredOfflineOnlineTracks)
    }

    @Test
    fun onlineStartupRewrapsExpiredHttpUrlToLazyQueueUri() {
        val state = PersistedWearPlaybackState(
            queue = listOf(persistedOnline, persistedLocal),
            currentIndex = 0,
            positionMs = 30_000L,
        )
        val restored = buildStartupRestoredQueue(
            restored = state,
            isNetworkAvailable = true,
            savePlayTime = true,
        )
        assertEquals(2, restored.items.size)
        assertEquals("lxqueue", restored.items[0].localConfiguration?.uri?.scheme)
        assertEquals(KnownQualities._320K, restored.items[0].streamQuality)
        assertEquals(0, restored.startIndex)
        assertEquals(0L, restored.startPositionMs)
        assertFalse(restored.shouldAutoPrepare)
    }

    @Test
    fun songDetailQualityBadgeResolvesOnlineAndLocalCorrectly() {
        val localFlac = MusicInfo(
            id = "local_1",
            name = "Lossless",
            singer = "Singer",
            source = KnownSources.LOCAL,
            meta = MusicInfoMetaLocal("local_1", "Album", filePath = "/Music/a.flac", ext = "flac"),
        )
        assertEquals(
            WearAudioQualityBadge.Lossless,
            resolveSongDetailQualityBadge(localFlac, currentQuality = null, localQualityBadge = null),
        )
        assertEquals(
            WearAudioQualityBadge.HiRes,
            resolveSongDetailQualityBadge(onlineSong, currentQuality = KnownQualities.FLAC_24BIT, localQualityBadge = null),
        )
        assertEquals(
            WearAudioQualityBadge.High,
            resolveSongDetailQualityBadge(onlineSong, currentQuality = KnownQualities._320K, localQualityBadge = null),
        )
        assertNull(
            resolveSongDetailQualityBadge(onlineSong, currentQuality = KnownQualities._128K, localQualityBadge = null),
        )
    }

    @Test
    fun chunkRangePartitionAndResumeMetaWorkCleanly() {
        val ranges = computeDownloadChunkRanges(totalBytes = 10_000_001L, threadCount = 3)
        assertEquals(3, ranges.size)
        assertEquals(0L, ranges.first().first)
        assertEquals(10_000_000L, ranges.last().last)
        assertEquals(10_000_001L, ranges.sumOf { it.last - it.first + 1L })
        assertEquals(123456L, parseContentRangeTotal("bytes 0-0/123456"))
        assertEquals(-1L, parseContentRangeTotal("bytes 0-0/*"))

        val tmp = File.createTempFile("wear_dl_meta", ".meta")
        try {
            val progress = longArrayOf(1024L, 2048L, 0L)
            writeChunkProgressMeta(tmp, 10_000_001L, progress)
            assertArrayEquals(progress, readChunkProgressMeta(tmp, 10_000_001L, 3))
            assertNull(readChunkProgressMeta(tmp, 999L, 3))
        } finally {
            tmp.delete()
        }
    }
}
