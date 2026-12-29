package cn.guoyujie666.music.compose.wear

import cn.guoyujie666.music.compose.core.player.AudioStreamInfo
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class WearLocalQualityTest {
    @Test fun conservativeMetadataOnlyClassification() {
        fun classify(codec: String?, rate: Int? = null, bits: Int? = null, kbps: Int? = null) =
            AudioStreamInfo(codec = codec, sampleRate = rate, bits = bits, kbps = kbps).localQuality()

        assertEquals(WearLocalAudioQuality.HiRes, classify("FLAC", 96000, 24))
        assertEquals(WearLocalAudioQuality.HiRes, classify("ALAC", 88200, 24))
        assertEquals(WearLocalAudioQuality.SQ, classify("FLAC", 48000, 24))
        assertEquals(WearLocalAudioQuality.SQ, classify("FLAC", 96000, 16))
        assertEquals(WearLocalAudioQuality.SQ, classify("PCM", 44100, 16))
        assertEquals(WearLocalAudioQuality.HQ, classify("MP3", kbps = 320))
        assertEquals(WearLocalAudioQuality.HQ, classify("AAC", 96000, 24, 256))
        assertEquals(WearLocalAudioQuality.Standard, classify("AAC", kbps = 128))
        assertNull(classify("MP3"))
        assertNull(classify("WAV", 96000, 24))
        assertNull(classify("flac24bit"))
        assertNull(classify(null, 192000, 32, 3000))
    }

    @Test fun versionsInvalidateAndConcurrentRowsShareTheProbe() = runBlocking {
        val cache = WearLocalQualityCache(capacity = 3)
        val original = WearLocalAudioSource("content://media/external/audio/media/7", 10000L, 3L, 7L)
        var probes = 0
        suspend fun read(source: WearLocalAudioSource) = cache.getOrProbe(source) {
            probes++
            AudioStreamInfo(codec = "FLAC", bits = 24, sampleRate = 96000)
        }
        assertTrue(List(6) { async { read(original) } }.awaitAll().all { it == WearLocalAudioQuality.HiRes })
        assertEquals(1, probes)
        read(original.copy(modified = 4L))
        read(original.copy(generation = 8L))
        read(original.copy(sizeBytes = 12000L))
        assertEquals(4, probes)
        read(original) // capacity eviction, old version is not retained forever
        assertEquals(5, probes)
    }

    @Test fun noStableVersionOrUnavailableFileCannotPoisonTheCache() = runBlocking {
        val cache = WearLocalQualityCache()
        val source = WearLocalAudioSource("file:///tmp/test.flac", 128L, 1L)
        assertNull(cache.getOrProbe(source) { null })
        assertEquals(WearLocalAudioQuality.SQ, cache.getOrProbe(source) { AudioStreamInfo(codec = "FLAC") })
        val noVersion = source.copy(modified = null)
        assertEquals(WearLocalAudioQuality.SQ, cache.getOrProbe(noVersion) { AudioStreamInfo(codec = "FLAC") })
        assertNull(cache.getOrProbe(noVersion) { null })
    }
}
