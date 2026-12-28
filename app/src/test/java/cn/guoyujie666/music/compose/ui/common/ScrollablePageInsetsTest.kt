package cn.guoyujie666.music.compose.ui.common

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

class ScrollablePageInsetsTest {
    @Test fun removesOnlyBottomInsetsAndReadsLatestScaffoldValues() {
        var actual = PaddingValues(start = 8.dp, top = 24.dp, end = 16.dp, bottom = 48.dp)
        val dynamicScaffoldPadding = object : PaddingValues {
            override fun calculateLeftPadding(layoutDirection: LayoutDirection) =
                actual.calculateLeftPadding(layoutDirection)
            override fun calculateTopPadding() = actual.calculateTopPadding()
            override fun calculateRightPadding(layoutDirection: LayoutDirection) =
                actual.calculateRightPadding(layoutDirection)
            override fun calculateBottomPadding() = actual.calculateBottomPadding()
        }
        val viewportPadding = dynamicScaffoldPadding.withoutBottom()
        assertEquals(8.dp, viewportPadding.calculateLeftPadding(LayoutDirection.Ltr))
        assertEquals(16.dp, viewportPadding.calculateLeftPadding(LayoutDirection.Rtl))
        assertEquals(8.dp, viewportPadding.calculateRightPadding(LayoutDirection.Rtl))
        assertEquals(24.dp, viewportPadding.calculateTopPadding())
        assertEquals(0.dp, viewportPadding.calculateBottomPadding())
        assertEquals(48.dp, dynamicScaffoldPadding.calculateBottomPadding())

        // App-bar collapse / inset updates are visible through the same wrapper.
        actual = PaddingValues(start = 12.dp, top = 16.dp, end = 20.dp, bottom = 24.dp)
        assertEquals(12.dp, viewportPadding.calculateLeftPadding(LayoutDirection.Ltr))
        assertEquals(20.dp, viewportPadding.calculateRightPadding(LayoutDirection.Ltr))
        assertEquals(16.dp, viewportPadding.calculateTopPadding())
        assertEquals(0.dp, viewportPadding.calculateBottomPadding())
        assertEquals(24.dp, dynamicScaffoldPadding.calculateBottomPadding())
    }
}
