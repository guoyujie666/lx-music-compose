package cn.guoyujie666.music.compose.ui.home

import androidx.compose.ui.unit.dp
import org.junit.Assert.*
import org.junit.Test

class HomeWideNavigationRailTest {
    @Test fun shortLandscapeUsesCompactScrollableRail() {
        assertTrue(needsCompactHomeRail(320.dp, 1f))
        assertTrue(needsCompactHomeRail(480.dp, 1f))
    }

    @Test fun largeTextAdaptsBeforeNativeRailCanClip() {
        assertFalse(needsCompactHomeRail(580.dp, 1f))
        assertTrue(needsCompactHomeRail(580.dp, 1.6f))
        assertFalse(needsCompactHomeRail(760.dp, 1.6f))
    }
}
