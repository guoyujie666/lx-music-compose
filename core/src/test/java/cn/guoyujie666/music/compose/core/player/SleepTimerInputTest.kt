package cn.guoyujie666.music.compose.core.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SleepTimerInputTest {
    @Test fun acceptsWholeMinutesAndTrimsOuterWhitespace() {
        assertEquals(1, parseSleepTimerMinutes("1"))
        assertEquals(30, parseSleepTimerMinutes(" 30 "))
        assertEquals(MAX_SLEEP_TIMER_MINUTES, parseSleepTimerMinutes(MAX_SLEEP_TIMER_MINUTES.toString()))
    }

    @Test fun rejectsZeroNegativeAndOversizedDurations() {
        listOf("0", "-1", "1441", "99999999999999999999").forEach {
            assertNull(it, parseSleepTimerMinutes(it))
        }
    }

    @Test fun rejectsBlankFractionsAndMixedInput() {
        listOf("", "   ", "1.5", "+1", "1 0", "10min", "１").forEach {
            assertNull(it, parseSleepTimerMinutes(it))
        }
    }
}
