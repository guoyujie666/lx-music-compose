package cn.guoyujie666.music.compose.core.lyric

import cn.guoyujie666.music.compose.core.model.LyricInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LrcParserRegressionTest {
    private val parser = LrcParser()

    @Test
    fun shortTimeTagsAlignAcrossAllLyricTracks() {
        val lines = parser.parse(
            lrc = "[00:01.5]A\n[00:02.32]B\n[00:03.005]C\n[01:00]D",
            tLrc = "[00:01.05]Translated",
            rLrc = "[00:01.5]Romanized",
            lxLrc = "[00:01.050]<0,150>A",
        ).lines
        assertEquals(listOf(1050L, 2320L, 3005L, 60000L), lines.map { it.timeMs })
        assertEquals("Translated", lines.first().translation)
        assertEquals("Romanized", lines.first().romaji)
        assertEquals("A", lines.first().words?.single()?.text)
    }

    @Test
    fun timedMetadataBeforeLyricsKeepsLineAndRoleIndicesAligned() {
        val parsed = parser.fromLyricInfo(LyricInfo(
            lyric = "[00:00.00][id:test]\n[00:01.00]正常歌词"
        ))
        assertEquals(listOf("[id:test]", "正常歌词"), parsed.lines.map { it.text })
        assertEquals(listOf(0L, 1_000L), parsed.lines.map { it.timeMs })
        assertTrue(parsed.lines.all { it.singerRole == SingerRole.Unknown })
    }

    @Test
    fun metadataOnlyLyricsHaveAnUnknownRoleForEveryLine() {
        val parsed = parser.parse("[00:00.00][id:test]\n[00:01.00][language:zh]")
        assertEquals(2, parsed.lines.size)
        assertTrue(parsed.lines.all { it.singerRole == SingerRole.Unknown })
    }

    @Test
    fun metadataBetweenDuetLinesDoesNotShiftOrChangeSingerRoles() {
        val parsed = parser.parse(
            "[00:00.00]男：第一句\n" +
                "[00:01.00][language:zh]\n" +
                "[00:02.00]第二句\n" +
                "[00:03.00]女：第三句\n" +
                "[00:04.00]\\[id:test]\n" +
                "[00:05.00]第四句\n" +
                "[00:06.00]合：最后一句"
        )
        assertEquals(listOf(
            SingerRole.Male, SingerRole.Unknown, SingerRole.Male,
            SingerRole.Female, SingerRole.Unknown, SingerRole.Female, SingerRole.Chorus
        ), parsed.lines.map { it.singerRole })
    }

    @Test
    fun sortingAndOffsetsPreserveMetadataRoleAlignment() {
        val parsed = parser.parse(
            "[offset:250]\n[00:02.00]女：后一句\n[00:00.00][id:test]\n[00:01.00]男：前一句"
        )
        assertEquals(listOf(250L, 1_250L, 2_250L), parsed.lines.map { it.timeMs })
        assertEquals(listOf(SingerRole.Unknown, SingerRole.Male, SingerRole.Female),
            parsed.lines.map { it.singerRole })
    }

    @Test
    fun metadataDoesNotBreakTranslationRomajiOrWordTiming() {
        val parsed = parser.parse(
            lrc = "[00:00.00][id:test]\n[00:01.00]<0,200>你<200,300>好",
            tLrc = "[00:01.00]Hello",
            rLrc = "[00:01.00]ni hao"
        )
        val line = parsed.lines[1]
        assertEquals("你好", line.text)
        assertEquals("Hello", line.translation)
        assertEquals("ni hao", line.romaji)
        assertEquals(listOf(LyricWord("你", 0L, 200L), LyricWord("好", 200L, 300L)), line.words)
    }

    @Test
    fun singleSingerAndEmptyLyricsKeepTheirExistingSemantics() {
        assertTrue(parser.parse("").lines.isEmpty())
        val parsed = parser.parse("[00:00.00]男：一句\n[00:01.00]另一句")
        assertEquals(2, parsed.lines.size)
        assertTrue(parsed.lines.all { it.singerRole == SingerRole.Unknown })
    }
}
