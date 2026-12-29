package cn.guoyujie666.music.compose.wear

import android.graphics.Bitmap
import cn.guoyujie666.music.compose.core.lyric.LrcParser
import cn.guoyujie666.music.compose.core.lyric.TtmlLyricParser
import cn.guoyujie666.music.compose.core.model.LyricInfo
import cn.guoyujie666.music.compose.wear.download.downloadLyrics
import cn.guoyujie666.music.compose.wear.download.embedWearTags
import cn.guoyujie666.music.compose.wear.lyrics.readEmbeddedLyrics
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WearAudioTagsTest {
    @get:Rule val folder = TemporaryFolder()
    private val normal = "[00:01.00]你好"
    private val words = "[00:01.00]<0,200>你<200,200>好"

    @Test fun wordsAreOptInAndCanFallBackToLines() {
        assertEquals(normal, downloadLyrics(LyricInfo(words), false))
        assertEquals(normal, downloadLyrics(LyricInfo(normal), true))
        val ttml = downloadLyrics(LyricInfo(normal, lxlyric = words), true)!!
        assertTrue(TtmlLyricParser.isTtml(ttml))
        val parsed = LrcParser().parse(ttml)
        assertEquals(1, parsed.lines.size)
        assertEquals("你好", parsed.lines[0].text)
        assertEquals(2, parsed.lines[0].words?.size)
        assertEquals("你", parsed.lines[0].words!![0].text)
        assertEquals("好", parsed.lines[0].words!![1].text)
        assertEquals(normal, downloadLyrics(LyricInfo(ttml), false))
    }

    @Test fun mp3AndFlacRoundTripWithoutChangingAudioOrDuplicatingPictures() = runBlocking {
        val image = ByteArrayOutputStream().apply {
            Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, this)
        }.toByteArray()
        val flac = ByteArrayOutputStream().apply {
            DataOutputStream(this).use {
                it.writeBytes("fLaC")
                it.writeInt(0x80000022.toInt())
                it.write(ByteArray(34))
            }
        }.toByteArray()
        val id3 = byteArrayOf(73, 68, 51, 3, 0, 0, 0, 0, 0, 12) +
            "TIT2\u0000\u0000\u0000\u0002\u0000\u0000\u0000A".toByteArray()
        val audio = byteArrayOf(-1, -5, 12, 45) + ByteArray(70_000) { it.toByte() }
        for (header in listOf(byteArrayOf(), id3, flac)) {
            val file = folder.newFile()
            file.writeBytes(header + audio)
            val ttml = downloadLyrics(LyricInfo(normal, lxlyric = words), true)!!
            embedWearTags(file, image, normal)
            assertEquals(normal, file.inputStream().use(::readEmbeddedLyrics))
            embedWearTags(file, image, ttml)
            val raw = file.inputStream().use(::readEmbeddedLyrics)!!
            assertTrue(TtmlLyricParser.isTtml(raw))
            val reparsed = LrcParser().parse(raw)
            assertEquals("你好", reparsed.lines.first().text)
            assertEquals(2, reparsed.lines.first().words?.size)
            val bytes = file.readBytes()
            assertArrayEquals(audio, bytes.copyOfRange(bytes.size - audio.size, bytes.size))
            val tags = String(bytes, 0, bytes.size - audio.size, Charsets.ISO_8859_1)
            val cover = image.toString(Charsets.ISO_8859_1)
            assertTrue(tags.contains(cover))
            assertEquals(tags.indexOf(cover), tags.lastIndexOf(cover))
            if (header === id3) assertTrue(tags.contains("TIT2"))
        }
    }

    @Test fun unsupportedOrTruncatedFilesRemainIntact() = runBlocking {
        for (bytes in listOf("RIFF1234".toByteArray(), "fLaC".toByteArray(), "ID3\u0004".toByteArray())) {
            val file = folder.newFile()
            file.writeBytes(bytes)
            runCatching { embedWearTags(file, null, normal) }
            assertArrayEquals(bytes, file.readBytes())
        }
    }
}
