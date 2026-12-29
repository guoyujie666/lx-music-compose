package cn.guoyujie666.music.compose.core.lyric

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TtmlLyricParserTest {

    private val parser = LrcParser()

    @Test
    fun parsesAppleMusicTtmlWithWordTimingTranslationRomajiBackgroundAndDuet() {
        val ttml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <tt xmlns="http://www.w3.org/ns/ttml"
                xmlns:ttm="http://www.w3.org/ns/ttml#metadata"
                xmlns:itunes="http://music.apple.com/lyric-ttml-internal"
                itunes:timing="Word">
              <head>
                <metadata>
                  <ttm:title>Backlight</ttm:title>
                  <ttm:agent type="person" xml:id="v1"><ttm:name>Singer A</ttm:name></ttm:agent>
                  <ttm:agent type="person" xml:id="v2"><ttm:name>Singer B</ttm:name></ttm:agent>
                  <ttm:agent type="group" xml:id="v1000"/>
                </metadata>
              </head>
              <body>
                <div begin="00:01.000" end="00:10.000">
                  <p begin="00:01.000" end="00:04.000" ttm:agent="v1">
                    <span begin="00:01.000" end="00:01.800">Hello</span> <span begin="00:01.900" end="00:03.200">world</span>
                    <span ttm:role="x-translation">你好世界</span>
                    <span ttm:role="x-roman">ha lo wo ru do</span>
                    <span ttm:role="x-bg" begin="00:03.300" end="00:03.900">
                      <span begin="00:03.300" end="00:03.900">(yeah)</span>
                    </span>
                  </p>
                  <p begin="00:04.500" end="00:07.000" ttm:agent="v2">Second voice</p>
                  <p begin="00:07.500" end="00:09.500" ttm:agent="v1000">Together now</p>
                </div>
              </body>
            </tt>
        """.trimIndent()

        assertTrue(TtmlLyricParser.isTtml(ttml))
        val parsed = parser.parse(ttml)
        assertEquals("Backlight", parsed.title)
        assertEquals(4, parsed.lines.size)

        val first = parsed.lines[0]
        assertEquals(1_000L, first.timeMs)
        assertEquals("Hello world", first.text)
        assertEquals("你好世界", first.translation)
        assertEquals("ha lo wo ru do", first.romaji)
        assertEquals(SingerRole.Male, first.singerRole)
        assertFalse(first.isBackgroundVocal)
        assertNotNull(first.words)
        assertEquals(2, first.words!!.size)
        assertEquals("Hello ", first.words!![0].text)
        assertEquals(0L, first.words!![0].startTime)
        assertEquals(800L, first.words!![0].duration)
        assertEquals("world", first.words!![1].text)
        assertEquals(900L, first.words!![1].startTime)

        val bg = parsed.lines[1]
        assertTrue(bg.isBackgroundVocal)
        assertEquals("(yeah)", bg.text)
        assertEquals(3_300L, bg.timeMs)

        assertEquals(SingerRole.Female, parsed.lines[2].singerRole)
        assertEquals(SingerRole.Chorus, parsed.lines[3].singerRole)
    }

    @Test
    fun parsesTimeExpressionsInMultipleUnits() {
        assertEquals(3_661_500L, TtmlLyricParser.parseTimeMs("01:01:01.5"))
        assertEquals(62_340L, TtmlLyricParser.parseTimeMs("01:02.34"))
        assertEquals(12_500L, TtmlLyricParser.parseTimeMs("12.5s"))
        assertEquals(450L, TtmlLyricParser.parseTimeMs("450ms"))
        assertEquals(2_000L, TtmlLyricParser.parseTimeMs("2000t", tickRate = 1000L))
    }

    @Test
    fun parsesEnhancedLrcYrcQrcAndSrtFormats() {
        val enhanced = "[00:05.00]<00:05.00>光<00:05.50>在<00:06.00>背<00:06.50>后"
        val enhancedParsed = parser.parse(enhanced)
        assertEquals(1, enhancedParsed.lines.size)
        assertEquals("光在背后", enhancedParsed.lines[0].text)
        assertEquals(4, enhancedParsed.lines[0].words?.size)

        val yrc = "[1000,2000](1000,500,0)逆(1500,600,0)光"
        val yrcParsed = parser.parse(yrc)
        assertEquals(1, yrcParsed.lines.size)
        assertEquals("逆光", yrcParsed.lines[0].text)
        assertEquals(2, yrcParsed.lines[0].words?.size)

        val qrc = "[2000,1500]星(2000,400)海(2400,600)"
        val qrcParsed = parser.parse(qrc)
        assertEquals(1, qrcParsed.lines.size)
        assertEquals("星海", qrcParsed.lines[0].text)
        assertEquals(2, qrcParsed.lines[0].words?.size)

        val srt = """
            1
            00:00:03,200 --> 00:00:06,000
            First subtitle line
            第一句翻译
        """.trimIndent()
        val srtParsed = parser.parse(srt)
        assertEquals(1, srtParsed.lines.size)
        assertEquals(3_200L, srtParsed.lines[0].timeMs)
        assertEquals("First subtitle line", srtParsed.lines[0].text)
        assertEquals("第一句翻译", srtParsed.lines[0].translation)
    }
}
