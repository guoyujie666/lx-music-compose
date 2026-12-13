package cn.guoyujie666.music.compose.wear.lyrics

import cn.guoyujie666.music.compose.core.lyric.LrcParser
import cn.guoyujie666.music.compose.wear.isLocalAudioReference
import cn.guoyujie666.music.compose.wear.onlineCoverUrl
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EmbeddedLyricsTest {
    private fun bytes(block: DataOutputStream.() -> Unit) = ByteArrayOutputStream().also {
        DataOutputStream(it).use(block)
    }.toByteArray()

    private fun syncSafe(value: Int) = ((value ushr 7) shl 8) or (value and 127)

    private fun id3(major: Int, payload: ByteArray): ByteArray {
        val frames = bytes {
            writeBytes("APIC")
            writeInt(3)
            writeShort(0)
            write(byteArrayOf(1, 2, 3))
            writeBytes("USLT")
            writeInt(if (major == 4) syncSafe(payload.size) else payload.size)
            writeShort(0)
            write(payload)
        }
        return bytes {
            writeBytes("ID3")
            writeByte(major)
            writeShort(0)
            writeInt(syncSafe(frames.size))
            write(frames)
        }
    }

    @Test fun id3SkipsPictureAndDecodesTimedUtf8() {
        val lyric = "[00:01.20]晴天\n[00:03.00]" + "x".repeat(140)
        val tag = id3(4, "\u0003zhoDescription\u0000$lyric".toByteArray())
        val raw = readEmbeddedLyrics(tag.inputStream())
        assertEquals(lyric, raw)
        val parsed = parseLocalLyrics(LrcParser(), requireNotNull(raw))!!
        assertEquals(1_200L, parsed.lines.first().timeMs)
        assertEquals("晴天", parsed.lines.first().text)
    }

    @Test fun utf16DescriptorAndPlainLyricsKeepOriginalOrder() {
        val text = "月光\n海岸"
        val payload = "\u0001zho".toByteArray() + "\uFEFF\u0000$text".toByteArray(Charsets.UTF_16LE)
        val raw = readEmbeddedLyrics(id3(3, payload).inputStream())
        assertEquals(text, raw)
        val parsed = parseLocalLyrics(LrcParser(), requireNotNull(raw))!!
        assertEquals(text.lines(), parsed.lines.map { it.text })
        assertFalse(WearLyricsUiState(parsed = parsed).isTimed)
    }

    @Test fun flacSkipsOtherTagsAndReadsVorbisLyrics() {
        val values = listOf("ARTIST=Example", "lyrics=[00:03.10]晴天")
        val comments = bytes {
            writeInt(0)
            writeInt(Integer.reverseBytes(values.size))
            for (text in values) {
                val value = text.toByteArray()
                writeInt(Integer.reverseBytes(value.size))
                write(value)
            }
        }
        val file = bytes {
            writeBytes("fLaC")
            writeInt((0x84 shl 24) or comments.size)
            write(comments)
        }
        assertEquals("[00:03.10]晴天", readEmbeddedLyrics(file.inputStream()))
        assertNull(readEmbeddedLyrics(file.copyOf(file.size - 1).inputStream()))
    }

    @Test fun malformedAndOversizedHeadersAreIgnored() {
        assertNull(readEmbeddedLyrics(byteArrayOf(1, 2, 3).inputStream()))
        val oversized = bytes { writeBytes("ID3"); writeByte(4); writeShort(0); writeInt(0x7f7f7f7f) }
        assertNull(readEmbeddedLyrics(oversized.inputStream()))
        assertNull(readEmbeddedLyrics(id3(3, "\u0003zhoMissing terminator".toByteArray()).inputStream()))
    }

    @Test fun audioReferencesAndRemotePicturesUseDifferentLoaders() {
        assertTrue(isLocalAudioReference("content://media/external/audio/media/42"))
        assertTrue(isLocalAudioReference("file:///music/track.flac"))
        assertTrue(isLocalAudioReference("/music/track.mp3"))
        assertFalse(isLocalAudioReference("//cdn.example/album.jpg"))
        assertNull(onlineCoverUrl("kw_789"))
        assertNull(onlineCoverUrl("https://cdn.example/audio.MP3?key=1"))
        assertEquals("https://cdn.example/400/p.jpg", onlineCoverUrl("//cdn.example/{size}/p.jpg"))
        assertEquals("https://cdn.example/p.jpg", onlineCoverUrl("http://cdn.example/p.jpg"))
    }
}
