package cn.guoyujie666.music.compose.ui.playdetail

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackRateDisplayTest {
    @Test fun fractionalRatesRemainVisibleRegardlessOfTheSettingTitle() {
        assertEquals("0.50×", formatPlaybackRate(0.5f, Locale.SIMPLIFIED_CHINESE))
        assertEquals("1.25×", formatPlaybackRate(1.25f, Locale.SIMPLIFIED_CHINESE))
        assertEquals("2.00×", formatPlaybackRate(2f, Locale.US))
    }

    @Test fun decimalSeparatorFollowsLocale() {
        assertEquals("1,75×", formatPlaybackRate(1.75f, Locale.GERMANY))
    }
}
