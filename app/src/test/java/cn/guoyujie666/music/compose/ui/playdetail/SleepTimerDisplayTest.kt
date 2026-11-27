package cn.guoyujie666.music.compose.ui.playdetail

import org.junit.Assert.assertEquals
import org.junit.Test

class SleepTimerDisplayTest {
    @Test fun formatsShortAndLongCountdowns() {
        assertEquals("00:01", formatSleepTimer(1))
        assertEquals("09:05", formatSleepTimer(545))
        assertEquals("1:00:00", formatSleepTimer(3600))
        assertEquals("24:00:00", formatSleepTimer(86_400))
    }
}
