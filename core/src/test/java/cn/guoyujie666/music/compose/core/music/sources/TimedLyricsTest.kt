package cn.guoyujie666.music.compose.core.music.sources

import org.junit.Assert.assertEquals
import org.junit.Test

class TimedLyricsTest {
    @Test
    fun yrcKeepsTheFirstWordAndRelativeTimings() {
        val parsed = WySource().parseYrcLyric("[1234,500](1234,200,0)你(1434,300,0)好")
        assertEquals("[00:01.234]你好" to "[00:01.234]<0,200>你<200,300>好", parsed)
    }

    @Test
    fun qrcKeepsWordsWithLeadingOrTrailingTimeTags() {
        val source = TxSource()
        val expected = "[00:01.234]你好" to "[00:01.234]<0,200>你<200,300>好"
        assertEquals(expected, source.parseQrcLines("[1234,500](1234,200)你(1434,300)好"))
        assertEquals(expected, source.parseQrcLines("[1234,500]你(1234,200)好(1434,300)"))
    }

    @Test
    fun qrcTranslationReusesMatchingOriginalTimestampsInOrder() {
        val original = "[ar:Artist]\n[00:01.000]一\n[00:02.000]二\n[00:03.000]三"
        val translation = "[00:01.012]One\n[00:02.000]//\n[00:02.990]Three"
        assertEquals("[00:01.000]One\n[00:03.000]Three", TxSource().fixTimeTag(translation, original))
    }
}
