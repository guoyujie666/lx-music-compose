package cn.guoyujie666.music.compose.core.player.superlyric

import android.app.Application
import cn.guoyujie666.music.compose.core.lyric.LyricLine
import cn.guoyujie666.music.compose.core.lyric.LyricWord
import cn.guoyujie666.music.compose.core.player.PlaybackLyricDocument
import com.hchen.superlyricapi.model.Lyric
import com.hchen.superlyricapi.v4.ILyricFrameListener
import com.hchen.superlyricapi.v4.ISuperLyricService
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowServiceManager

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class SuperLyricOfficialTransportTest {
    @Test fun releasedAarDiscoversV4ServiceEncodesFullWordDocumentAndClears() {
        val doc = PlaybackLyricDocument(
            7, "local_synthetic", "Synthetic", "Artist", "Album", listOf(
                LyricLine(
                    timeMs = 1000,
                    text = "alpha",
                    translation = "translation",
                    romaji = "phonetic",
                    words = listOf(LyricWord("alpha", 200, 500)),
                ),
            ),
        )
        val publication = SuperLyricPublication(1, doc, "request:7:1", 2000)
        // Use the actual AAR's discovery path, not a production stub.
        assertEquals(SuperLyricResult.UNAVAILABLE_OR_REJECTED, OfficialSuperLyricTransport.publish(publication))
        var frame: ByteArray? = null
        var clears = 0
        val service = object : ISuperLyricService.Stub() {
            override fun publish(bytes: ByteArray): Int {
                frame = bytes.copyOf()
                return 0 // actual Publisher.PublishResult.OK code
            }
            override fun clear() { clears++ }
            override fun registerListener(listener: ILyricFrameListener): Int = 0
            override fun unregisterListener(listener: ILyricFrameListener) = Unit
            override fun latest(): ByteArray = byteArrayOf()
            override fun getApiVersion(): Int = 40
        }
        ShadowServiceManager.addBinderService("super_lyric.v4", ISuperLyricService::class.java, service)
        assertEquals(SuperLyricResult.ACCEPTED, OfficialSuperLyricTransport.publish(publication))
        val bytes = requireNotNull(frame)
        assertTrue(bytes.isNotEmpty())
        // Wire codec is library-internal; deliberately decode only in this verification test.
        // This validates the published payload through the same released AAR codec.
        val wireClass = Class.forName("com.hchen.superlyricapi.wire.Frame")
        val decoded = wireClass.getMethod("decode", ByteArray::class.java).invoke(null, bytes)
        val received = wireClass.getMethod("getDoc").invoke(decoded) as Lyric
        assertEquals("Synthetic", received.title)
        assertEquals("translation", received.lines.single().translation)
        assertEquals("phonetic", received.lines.single().phonetic)
        assertEquals(1200L, received.lines.single().words!!.single().start)
        assertEquals(1700L, received.lines.single().words!!.single().end)
        OfficialSuperLyricTransport.clear()
        assertEquals(1, clears)
    }
}
