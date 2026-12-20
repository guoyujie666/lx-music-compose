package cn.guoyujie666.music.compose.core.player

import java.nio.ByteBuffer
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class AudioStreamInfoTest {
    @Test fun rangeLengthIsNotTheTotalSize() {
        assertEquals(23000000L, streamLength(206, "bytes 0-8191/23000000", "8192"))
        assertNull(streamLength(206, "bytes 0-8191/*", "8192"))
        assertNull(streamLength(206, null, "8192"))
        assertEquals(3200000L, streamLength(200, null, "3200000"))
        assertNull(streamLength(200, null, "-1"))
    }

    @Test fun flacStreamInfoHasRealDepthRateChannelsAndApproximateAverage() {
        val data = ByteBuffer.allocate(42).put("fLaC".toByteArray()).putInt(34)
        data.putLong(18, (96000L shl 44) or (1L shl 41) or (23L shl 36) or 9600000L)
        val info = audioStreamInfo(data.array(), 30000000)
        assertEquals(AudioStreamInfo(30000000, "FLAC", 96000, 24, 2, 2400, true), info)
        assertEquals("FLAC · ≈2400 kbps · 24 bit · 96 kHz · 2 ch · 30.0 MB", info.description())
        assertNull(audioStreamInfo(data.array(), null).kbps)
    }

    @Test fun mpegHeaderAfterId3IsNotInferredFromTheQualityLabel() {
        val data = byteArrayOf(73, 68, 51, 3, 0, 0, 0, 0, 0, 1, 0, -1, -5, -112, 0)
        assertEquals(11, id3End(data))
        assertEquals(AudioStreamInfo(null, "MP3", 44100, null, 2, 128), audioStreamInfo(data, null))
        assertTrue(audioStreamInfo(data, null).description()!!.contains("44.1 kHz"))
        assertNull(audioStreamInfo(data.copyOf(13), null).description())
    }

    @Test fun unknownAndTruncatedHeadersDoNotInventParameters() {
        assertEquals("3.0 MB", audioStreamInfo(ByteArray(100), 3000000).description())
        for (header in listOf("fLaC", "RIFF1234WAVE", "OggS", "1234ftyp", "ID3")) {
            for (n in 0..80) audioStreamInfo(header.toByteArray().copyOf(n), null)
        }
        assertNull(audioStreamInfo("fLaC".toByteArray(), 42).bits)
        assertNull(audioStreamInfo(ByteArray(10) { -1 }, null).codec)
    }

    @Test fun probeUsesCurrentStreamFirstAndDeduplicatesByUrl() = runTest {
        val calls = mutableListOf<String>()
        val result = probePlaybackQualities("flac") {
            calls += it
            ProbedStream(if (it == "320k") "second" else "same", AudioStreamInfo(codec = "MP3"))
        }.toList()
        assertEquals("flac", calls.first())
        assertEquals(listOf("flac", "320k"), result.map { it.first })
    }
}
