package cn.guoyujie666.music.compose.ui.common

import cn.guoyujie666.music.compose.core.lyric.LyricWord
import org.junit.Assert.assertEquals
import org.junit.Test

class MiniLyricMarqueeTest {
    @Test fun followsMeasuredWordsWithRestsAndBackwardSeeks() {
        val words = listOf(LyricWord("A", 100, 300), LyricWord("wide", 900, 1000))
        val edges = floatArrayOf(0f, 80f, 300f)
        fun offset(ms: Long) = marqueeOffset(ms, 100, 300, words, edges)
        assertEquals(0f, offset(90), 0f)
        assertEquals(30f, offset(400), 0f)
        assertEquals(30f, offset(800), 0f)
        assertEquals(140f, offset(1400), 0f)
        assertEquals(200f, offset(1900), 0f)
        assertEquals(30f, offset(600), 0f)
    }

    @Test fun untimedLyricsUseFourSecondsAndNeverMoveShortLines() {
        fun offset(ms: Long, width: Int = 300) = marqueeOffset(ms, 100, width, emptyList(), floatArrayOf())
        assertEquals(0f, offset(-1), 0f)
        assertEquals(0f, offset(0), 0f)
        assertEquals(100f, offset(2000), 0f)
        assertEquals(200f, offset(4000), 0f)
        assertEquals(200f, offset(8000), 0f)
        assertEquals(0f, offset(2000, 90), 0f)
        assertEquals(0f, offset(2000, 100), 0f)
    }
}
