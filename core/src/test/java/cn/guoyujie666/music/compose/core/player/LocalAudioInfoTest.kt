package cn.guoyujie666.music.compose.core.player

import java.nio.ByteBuffer
import org.junit.Assert.*
import org.junit.Test

class LocalAudioInfoTest {
    @Test fun localHeaderReadsOnlyMetadataAndSeeksOverLargeId3Tags() {
        val tagLength = 1_000_000
        val id3 = ByteArray(10 + 20).apply {
            this[0] = 73; this[1] = 68; this[2] = 51; this[3] = 3
            for (i in 0..3) this[9 - i] = ((tagLength ushr (7 * i)) and 127).toByte()
        }
        val flac = ByteBuffer.allocate(42).put("fLaC".toByteArray()).putInt(34)
        flac.putLong(18, (96000L shl 44) or (1L shl 41) or (23L shl 36) or 9600000L)
        val reads = mutableListOf<Pair<Long, Int>>()
        val info = inspectLocalAudioHeader(30_000_000L) { offset, count ->
            reads.add(offset to count)
            when (offset) {
                0L -> id3
                tagLength + 10L -> flac.array()
                else -> error("unexpected seek")
            }
        }
        assertEquals(listOf(0L to 8192, tagLength + 10L to 8192), reads)
        assertEquals("FLAC", info?.codec)
        assertEquals(96000, info?.sampleRate)
        assertEquals(24, info?.bits)
    }

    @Test fun containerSignaturesAndTruncatedMetadataDoNotInventQuality() {
        assertNull(inspectLocalAudioHeader(4L) { _, _ -> "fLaC".toByteArray() })
        assertNull(inspectLocalAudioHeader(20L) { _, _ -> ByteArray(20) })
        for (header in listOf("RIFF1234WAVE", "OggS", "1234ftyp")) {
            assertNull(inspectLocalAudioHeader(header.length.toLong()) { _, _ -> header.toByteArray() })
        }
    }
}
