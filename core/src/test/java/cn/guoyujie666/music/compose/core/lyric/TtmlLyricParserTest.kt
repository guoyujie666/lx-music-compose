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

    @Test
    fun parsesTtmlRelativeContainerAndSpanTimingIncludingSeqAndDur() {
        val ttml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <tt xmlns="http://www.w3.org/ns/ttml">
              <body>
                <div begin="00:10.000" end="00:25.000">
                  <p begin="00:01.000" end="00:05.000">
                    <span begin="00:00.000" end="00:01.200">Hello</span> <span begin="00:01.500" dur="1.0s">world</span>
                  </p>
                </div>
                <div begin="00:20.000" timeContainer="seq">
                  <p dur="2s">Seq one</p>
                  <p dur="3s">Seq two</p>
                </div>
              </body>
            </tt>
        """.trimIndent()

        val parsed = parser.parse(ttml)
        assertEquals(3, parsed.lines.size)

        val relLine = parsed.lines[0]
        assertEquals(11_000L, relLine.timeMs)
        assertEquals("Hello world", relLine.text)
        assertNotNull(relLine.words)
        assertEquals(2, relLine.words!!.size)
        assertEquals(0L, relLine.words!![0].startTime)
        assertEquals(1_200L, relLine.words!![0].duration)
        assertEquals(1_500L, relLine.words!![1].startTime)
        assertEquals(1_000L, relLine.words!![1].duration)

        assertEquals(20_000L, parsed.lines[1].timeMs)
        assertEquals("Seq one", parsed.lines[1].text)
        assertEquals(22_000L, parsed.lines[2].timeMs)
        assertEquals("Seq two", parsed.lines[2].text)
    }

    @Test
    fun preservesMixedUntimedTextAlongsideTimedSpansInTtml() {
        val ttml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata" xmlns:itunes="http://music.apple.com/lyric-ttml-internal" itunes:timing="Word">
              <body>
                <div>
                  <p begin="00:01.000" end="00:06.000">
                    Intro <span begin="00:02.000" end="00:03.000">world</span><span>,</span> <span begin="00:03.500" end="00:04.500">shine</span>!
                    <span ttm:role="x-bg" begin="00:04.500" end="00:05.800">(oh <span begin="00:04.800" end="00:05.500">yeah</span>!)</span>
                  </p>
                </div>
              </body>
            </tt>
        """.trimIndent()

        val parsed = parser.parse(ttml)
        assertEquals(2, parsed.lines.size)

        val main = parsed.lines[0]
        assertEquals("Intro world, shine!", main.text)
        assertNotNull(main.words)
        assertEquals("Intro world, shine!", main.words!!.joinToString("") { it.text })

        val bg = parsed.lines[1]
        assertTrue(bg.isBackgroundVocal)
        assertEquals("(oh yeah!)", bg.text)
        assertNotNull(bg.words)
        assertEquals("(oh yeah!)", bg.words!!.joinToString("") { it.text })
    }

    @Test
    fun rejectsUnsafeOrExcessiveTtmlXmlRegardlessOfPlatformParserFeatures() {
        val doctypeTtml = """
            <?xml version="1.0"?>
            <!DOCTYPE tt [ <!ENTITY xxe "evil"> ]>
            <tt xmlns="http://www.w3.org/ns/ttml"><body><div><p begin="0s" end="2s">&xxe;</p></div></body></tt>
        """.trimIndent()
        assertFalse(TtmlLyricParser.validateXmlSafety(doctypeTtml))
        assertTrue(TtmlLyricParser.parse(doctypeTtml).lines.isEmpty())

        val deepOpen = "<div>".repeat(TtmlLyricParser.MAX_XML_DEPTH + 5)
        val deepClose = "</div>".repeat(TtmlLyricParser.MAX_XML_DEPTH + 5)
        val deepTtml = "<tt xmlns=\"http://www.w3.org/ns/ttml\"><body>$deepOpen<p begin=\"0s\">x</p>$deepClose</body></tt>"
        assertFalse(TtmlLyricParser.validateXmlSafety(deepTtml))
        assertTrue(TtmlLyricParser.parse(deepTtml).lines.isEmpty())

        val oversizedTtml = "<tt xmlns=\"http://www.w3.org/ns/ttml\"><body><div><p begin=\"0s\">" +
            "a".repeat(TtmlLyricParser.MAX_TTML_LENGTH + 10) + "</p></div></body></tt>"
        assertFalse(TtmlLyricParser.validateXmlSafety(oversizedTtml))
        assertTrue(TtmlLyricParser.parse(oversizedTtml).lines.isEmpty())
    }

    @Test
    fun preservesMultiLineSrtLyricsWithoutDroppingLines() {
        val multiLineSameLang = """
            1
            00:00:01,000 --> 00:00:04,000
            Line one of chorus
            Line two of chorus
            Line three of chorus

            2
            00:00:05,000 --> 00:00:08,000
            First English line
            Second English line
            中文翻译行
        """.trimIndent()

        val parsed = parser.parse(multiLineSameLang)
        assertEquals(2, parsed.lines.size)
        assertEquals("Line one of chorus\nLine two of chorus\nLine three of chorus", parsed.lines[0].text)
        assertEquals(null, parsed.lines[0].translation)
        assertEquals("First English line\nSecond English line", parsed.lines[1].text)
        assertEquals("中文翻译行", parsed.lines[1].translation)
    }

    @Test
    fun resolvesW3cTtmlRelativeTimingEvenWhenChildBeginExceedsParentBegin() {
        val ttml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <tt xmlns="http://www.w3.org/ns/ttml">
              <body>
                <div begin="00:10.000" end="00:40.000">
                  <p begin="00:15.000" end="00:30.000">
                    <span begin="00:00.500" end="00:02.000">Later</span> <span begin="00:12.000" end="00:14.000">still</span>
                  </p>
                </div>
              </body>
            </tt>
        """.trimIndent()

        val parsed = parser.parse(ttml)
        assertEquals(1, parsed.lines.size)
        val line = parsed.lines[0]
        // 10s parent div + 15s child p = 25s (must NOT be guessed as absolute 15s)
        assertEquals(25_000L, line.timeMs)
        assertEquals("Later still", line.text)
        assertNotNull(line.words)
        assertEquals(2, line.words!!.size)
        assertEquals(500L, line.words!![0].startTime)
        assertEquals(1_500L, line.words!![0].duration)
        // 12s relative to p begin (25s) -> abs 37s, relStart 12_000ms (within p end 40s)
        assertEquals(12_000L, line.words!![1].startTime)
        assertEquals(2_000L, line.words!![1].duration)
    }

    @Test
    fun handlesEndOnlyParagraphImplicitBeginAndClampsWordsToParentBounds() {
        val ttml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <tt xmlns="http://www.w3.org/ns/ttml">
              <body>
                <p end="00:05.000">Intro only end</p>
                <div begin="00:10.000" end="00:30.000">
                  <p end="00:04.000">Div end only</p>
                  <p>
                    <span begin="00:02.000" end="00:04.000">Implicit</span> <span begin="00:05.000" end="00:07.000">origin</span>
                  </p>
                  <p begin="00:15.000" end="00:22.000">
                    <span begin="00:00.500" end="00:02.000">In</span> <span begin="00:04.000" end="00:09.000">clamped</span> <span begin="00:12.000" end="00:14.000">outside</span>
                  </p>
                </div>
              </body>
            </tt>
        """.trimIndent()

        val parsed = parser.parse(ttml)
        assertEquals(4, parsed.lines.size)

        // 1. Root end-only paragraph starts at 0ms
        assertEquals(0L, parsed.lines[0].timeMs)
        assertEquals("Intro only end", parsed.lines[0].text)

        // 2. Div end-only paragraph inherits div begin (10s)
        assertEquals(10_000L, parsed.lines[1].timeMs)
        assertEquals("Div end only", parsed.lines[1].text)

        // 3. Untimed <p> under div(10s): child spans relative to 10s -> 12s and 15s (NOT double-added to 14s)
        val implicitLine = parsed.lines[2]
        assertEquals(12_000L, implicitLine.timeMs)
        assertEquals("Implicit origin", implicitLine.text)
        assertEquals(2, implicitLine.words?.size)
        assertEquals(0L, implicitLine.words!![0].startTime)
        assertEquals(2_000L, implicitLine.words!![0].duration)
        assertEquals(3_000L, implicitLine.words!![1].startTime)
        assertEquals(2_000L, implicitLine.words!![1].duration)

        // 4. Parent <p> is [25s, 30s] (clamped by div end 30s):
        //    - "In": [25.5s, 27s] -> relStart 500, dur 1500
        //    - "clamped": raw [29s, 34s] -> clamped to [29s, 30s], relStart 4000, dur 1000
        //    - "outside": raw [37s, 39s] >= 30s -> clipped out completely
        val clampedLine = parsed.lines[3]
        assertEquals(25_000L, clampedLine.timeMs)
        assertEquals("In clamped", clampedLine.text)
        assertEquals(2, clampedLine.words?.size)
        assertEquals(500L, clampedLine.words!![0].startTime)
        assertEquals(1_500L, clampedLine.words!![0].duration)
        assertEquals(4_000L, clampedLine.words!![1].startTime)
        assertEquals(1_000L, clampedLine.words!![1].duration)
    }

    @Test
    fun inheritsParentTimingForUntimedParagraphAndUsesEarlierOfEndAndDur() {
        val ttml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <tt xmlns="http://www.w3.org/ns/ttml">
              <body>
                <div begin="10s" end="20s">
                  <p>Plain</p>
                </div>
                <div begin="30s" dur="6s" end="50s">
                  <p begin="0s" dur="10s" end="20s">
                    <span begin="0s" dur="2s" end="5s">Short</span> <span begin="3s" dur="5s" end="4s">EarlierEnd</span> <span begin="7s" dur="2s">ClippedByDivDur</span>
                  </p>
                </div>
              </body>
            </tt>
        """.trimIndent()

        val parsed = parser.parse(ttml)
        assertEquals(2, parsed.lines.size)

        // 1. Untimed <p> inside timed <div> inherits parent's active interval (10s..20s)
        assertEquals(10_000L, parsed.lines[0].timeMs)
        assertEquals("Plain", parsed.lines[0].text)
        assertEquals(null, parsed.lines[0].words)

        // 2. div active end = min(30s + 6s, 50s) = 36s; p active end = min(30s + 10s, 30s + 20s, 36s) = 36s
        //    - "Short": begin 30s, min(30s + 2s, 30s + 5s) = 32s -> start 0, dur 2000
        //    - "EarlierEnd": begin 33s, min(33s + 5s, 30s + 4s) = 34s -> start 3000, dur 1000
        //    - "ClippedByDivDur": begin 37s >= 36s -> clipped out
        val durLine = parsed.lines[1]
        assertEquals(30_000L, durLine.timeMs)
        assertEquals("Short EarlierEnd", durLine.text)
        assertEquals(2, durLine.words?.size)
        assertEquals(0L, durLine.words!![0].startTime)
        assertEquals(2_000L, durLine.words!![0].duration)
        assertEquals(3_000L, durLine.words!![1].startTime)
        assertEquals(1_000L, durLine.words!![1].duration)
    }

    @Test
    fun preservesBackgroundVocalTranslationAndRomajiAcrossTtmlRoundTrip() {
        val original = ParsedLyric(
            title = "Harmony Test",
            artist = "Singer",
            lines = listOf(
                LyricLine(
                    timeMs = 1_000L,
                    text = "Main line",
                    translation = "主唱翻译",
                    romaji = "mein rain",
                    words = listOf(
                        LyricWord("Main ", 0L, 600L),
                        LyricWord("line", 600L, 700L),
                    ),
                    singerRole = SingerRole.Male,
                    isBackgroundVocal = false,
                ),
                LyricLine(
                    timeMs = 2_500L,
                    text = "(oh yeah)",
                    translation = "（和声翻译）",
                    romaji = "o ye",
                    words = listOf(
                        LyricWord("(oh ", 0L, 400L),
                        LyricWord("yeah)", 400L, 500L),
                    ),
                    singerRole = SingerRole.Female,
                    isBackgroundVocal = true,
                ),
            ),
        )

        val serialized = TtmlLyricSerializer.serialize(original)
        assertNotNull(serialized)
        val roundTripped = parser.parse(serialized!!)
        assertEquals(2, roundTripped.lines.size)

        val bg = roundTripped.lines[1]
        assertTrue(bg.isBackgroundVocal)
        assertEquals(2_500L, bg.timeMs)
        assertEquals("(oh yeah)", bg.text)
        assertEquals("（和声翻译）", bg.translation)
        assertEquals("o ye", bg.romaji)
        assertEquals(2, bg.words?.size)
    }

    @Test
    fun preservesParenthesesInYrcAndQrcAndHandlesOverflowNumbersSafely() {
        val yrcWithParens = "[1000,3000](1000,500,0)Hello (world) (1500,600,0)(yeah!)"
        val yrcParsed = parser.parse(yrcWithParens)
        assertEquals(1, yrcParsed.lines.size)
        assertEquals("Hello (world) (yeah!)", yrcParsed.lines[0].text)
        assertEquals(2, yrcParsed.lines[0].words?.size)

        val qrcWithParens = "[2000,2000]Hello (world)(2000,500) (yeah!)(2500,600)"
        val qrcParsed = parser.parse(qrcWithParens)
        assertEquals(1, qrcParsed.lines.size)
        assertEquals("Hello (world) (yeah!)", qrcParsed.lines[0].text)
        assertEquals(2, qrcParsed.lines[0].words?.size)

        val huge = "999999999999999999999999999999"
        val overflowYrc = "[$huge,1000]($huge,$huge,0)bad\n[1000,2000](1000,300,0)A($huge,300,0)B(1600,300,0)C"
        val overflowYrcParsed = parser.parse(overflowYrc)
        assertEquals(1, overflowYrcParsed.lines.size)
        assertEquals("ABC", overflowYrcParsed.lines[0].text)
        assertEquals(null, overflowYrcParsed.lines[0].words)

        val overflowQrc = "[1000,2000]A(1000,300)B($huge,300)C(1600,300)"
        val overflowQrcParsed = parser.parse(overflowQrc)
        assertEquals(1, overflowQrcParsed.lines.size)
        assertEquals("ABC", overflowQrcParsed.lines[0].text)
        assertEquals(null, overflowQrcParsed.lines[0].words)

        val overflowLx = "[00:01.00]<0,300>A<$huge,300>B<600,300>C"
        val overflowLxParsed = parser.parse(overflowLx)
        assertEquals(1, overflowLxParsed.lines.size)
        assertEquals("ABC", overflowLxParsed.lines[0].text)
        assertEquals(null, overflowLxParsed.lines[0].words)

        assertEquals(null, TtmlLyricParser.parseTimeMs("${huge}s"))
        assertEquals(null, TtmlLyricParser.parseTimeMs("$huge:00:00.000"))
        assertEquals(null, TtmlLyricParser.parseTimeMs(huge))
    }
}
