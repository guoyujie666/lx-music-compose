package cn.guoyujie666.music.compose.wear.lyrics

import cn.guoyujie666.music.compose.core.lyric.LrcParser
import cn.guoyujie666.music.compose.core.lyric.TtmlLyricParser
import cn.guoyujie666.music.compose.wear.download.downloadLyrics
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.Deflater
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WearMultiSourceLyricTest {

    @Test
    fun neteaseYrcAndTranslationProduceUnifiedPlaybackAndDownloadLyrics() {
        val body = """
            {
              "code": 200,
              "lrc": {
                "lyric": "[00:01.00]Hello world\n[00:05.00]Good night"
              },
              "tlyric": {
                "lyric": "[00:01.05]你好世界\n[00:05.00]晚安"
              },
              "yrc": {
                "lyric": "[1000,2000](1000,900,0)Hello (1900,1100,0)world\n[5000,1800](5000,800,0)Good (5800,1000,0)night"
              }
            }
        """.trimIndent()

        val info = WearLyricProcessor.parseNeteaseLyricJson(body)
        assertNotNull(info)
        assertNotNull(info!!.tlyric)
        assertNotNull(info.lxlyric)
        assertTrue(info.tlyric!!.contains("[00:01.00]你好世界"))
        assertTrue(info.lxlyric!!.contains("<0,900>Hello "))

        // Playback parser consumes the exact same LyricInfo
        val parsed = LrcParser().fromLyricInfo(info)
        assertEquals(2, parsed.lines.size)
        assertEquals("Hello world", parsed.lines[0].text)
        assertEquals("你好世界", parsed.lines[0].translation)
        assertTrue((parsed.lines[0].words?.size ?: 0) >= 2)

        // Download serializer consumes the exact same LyricInfo
        val downloadedWord = downloadLyrics(info, preferWords = true)
        assertNotNull(downloadedWord)
        assertTrue(TtmlLyricParser.isTtml(downloadedWord!!))
        assertTrue(downloadedWord.contains("你好世界"))

        val downloadedStandard = downloadLyrics(info, preferWords = false)
        assertNotNull(downloadedStandard)
        assertTrue(downloadedStandard!!.contains("Hello world"))
        assertTrue(downloadedStandard.contains("你好世界"))
    }

    @Test
    fun qqBase64AndHtmlEntitiesDecodeCleanly() {
        val orig = Base64.getEncoder().encodeToString("[00:02.00]Don&apos;t stop\n[00:06.00]Keep going".toByteArray())
        val trans = Base64.getEncoder().encodeToString("[00:02.10]别停下\n[00:06.00]继续前行".toByteArray())
        val body = """{"retcode":0,"lyric":"$orig","trans":"$trans"}"""

        val info = WearLyricProcessor.parseQqLyricJson(body)
        assertNotNull(info)
        assertTrue(info!!.lyric.contains("Don't stop"))
        assertTrue(info.tlyric!!.contains("[00:02.00]别停下"))
    }

    @Test
    fun kugouKrcDecryptsAndExtractsTranslationAndWordTiming() {
        val langJson = """
            {
              "content": [
                {"type": 1, "lyricContent": [["第一行翻译"], ["第二行翻译"]]},
                {"type": 0, "lyricContent": [["di yi hang"], ["di er hang"]]}
              ]
            }
        """.trimIndent()
        val langB64 = Base64.getEncoder().encodeToString(langJson.toByteArray(Charsets.UTF_8))
        val krcPlain = """
            [language:$langB64]
            [1000,2000]<0,1000,0>Hello <1000,1000,0>world
            [4000,2000]<0,900,0>Second <900,1100,0>line
        """.trimIndent()

        // Encrypt using KRC format: "krc1" + XOR(zlib(krcPlain))
        val deflater = Deflater()
        deflater.setInput(krcPlain.toByteArray(Charsets.UTF_8))
        deflater.finish()
        val zlibOut = ByteArrayOutputStream()
        val buf = ByteArray(1024)
        while (!deflater.finished()) {
            val n = deflater.deflate(buf)
            if (n > 0) zlibOut.write(buf, 0, n)
        }
        deflater.end()
        val compressed = zlibOut.toByteArray()
        val key = intArrayOf(64, 71, 97, 119, 94, 50, 116, 71, 81, 54, 49, 45, 206, 210, 110, 105)
        val encoded = ByteArray(4 + compressed.size)
        encoded[0] = 'k'.code.toByte()
        encoded[1] = 'r'.code.toByte()
        encoded[2] = 'c'.code.toByte()
        encoded[3] = '1'.code.toByte()
        for (i in compressed.indices) {
            encoded[i + 4] = ((compressed[i].toInt() and 0xff) xor key[i and 15]).toByte()
        }
        val b64Payload = Base64.getEncoder().encodeToString(encoded)

        val decoded = WearLyricProcessor.decodeKugouKrc(b64Payload)
        assertNotNull(decoded)
        val info = WearLyricProcessor.convertKrcToLyricInfo(decoded)
        assertNotNull(info)
        assertTrue(info!!.lyric.contains("[00:01.00]Hello world"))
        assertTrue(info.tlyric!!.contains("[00:01.00]第一行翻译"))
        assertTrue(info.rlyric!!.contains("[00:01.00]di yi hang"))
        assertTrue(info.lxlyric!!.contains("<0,1000>Hello "))
    }

    @Test
    fun kuwoInterleavedBilingualPairsSplitIntoMainAndTranslation() {
        val body = """
            {
              "data": {
                "lrclist": [
                  {"time": "1.50", "lineLyric": "Never gonna give you up"},
                  {"time": "1.55", "lineLyric": "永远不会放弃你"},
                  {"time": "5.00", "lineLyric": "Never gonna let you down"},
                  {"time": "5.10", "lineLyric": "永远不会让你失望"}
                ]
              }
            }
        """.trimIndent()

        val info = WearLyricProcessor.parseKuwoLyricJson(body)
        assertNotNull(info)
        assertTrue(info!!.lyric.contains("Never gonna give you up"))
        assertTrue(info.tlyric!!.contains("永远不会放弃你"))
    }

    @Test
    fun songMatcherPrefersStudioMatchOverRemixAndDetectsForeignLyrics() {
        val query = WearLyricSongMatcher.parseQuery("Shape of You", "Ed Sheeran", 233_000L)
        val studio = WearLyricCandidate(
            id = "ne:1",
            rawId = "1",
            provider = WearLyricProvider.NETEASE,
            title = "Shape of You",
            artist = "Ed Sheeran",
            durationMs = 233_500L,
        )
        val remix = WearLyricCandidate(
            id = "ne:2",
            rawId = "2",
            provider = WearLyricProvider.NETEASE,
            title = "Shape of You (DJ Remix)",
            artist = "Ed Sheeran",
            durationMs = 260_000L,
        )

        val studioScore = WearLyricSongMatcher.scoreCandidate(query, studio)
        val remixScore = WearLyricSongMatcher.scoreCandidate(query, remix)
        assertTrue("Expected studio ($studioScore) > remix ($remixScore)", studioScore > remixScore + 25)

        assertTrue(
            WearLyricProcessor.isPredominantlyForeign(
                "[00:01.00]The club isn't the best place to find a lover\n[00:04.00]So the bar is where I go",
            ),
        )
        assertFalse(
            WearLyricProcessor.isPredominantlyForeign(
                "[00:01.00]窗外的麻雀在电线杆上多嘴\n[00:04.00]你说这一句很有夏天的感觉",
            ),
        )
    }
}
