package cn.guoyujie666.music.compose.ui.common

import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import org.junit.Assert.assertEquals
import org.junit.Test

class TouchMenuPositionProviderTest {
    private val window = IntSize(400, 640)
    private val menu = IntSize(160, 180)

    @Test
    fun followsDifferentTouchPositionsOnTheSameRow() {
        val row = IntRect(16, 98, 384, 154)
        val left = TouchMenuPositionProvider(IntOffset(48, 24), margin = 8)
        val right = TouchMenuPositionProvider(IntOffset(160, 36), margin = 8)
        assertEquals(IntOffset(64, 122), left.calculatePosition(row, window, LayoutDirection.Ltr, menu))
        assertEquals(IntOffset(176, 134), right.calculatePosition(row, window, LayoutDirection.Ltr, menu))
        assertEquals(TransformOrigin(0f, 0f), right.transformOrigin)
    }

    @Test
    fun nearTheBottomRightMovesAboveAndScalesFromTheTouch() {
        val row = IntRect(16, 560, 384, 616)
        val provider = TouchMenuPositionProvider(IntOffset(344, 40), margin = 8)
        assertEquals(IntOffset(232, 420), provider.calculatePosition(row, window, LayoutDirection.Ltr, menu))
        assertEquals(TransformOrigin(0.8f, 1f), provider.transformOrigin)
    }

    @Test
    fun keyboardUsesTheTrailingEdgeAndPlacementMirrorsForRtl() {
        val row = IntRect(16, 98, 384, 154)
        val provider = TouchMenuPositionProvider(null, margin = 8)
        assertEquals(IntOffset(224, 154), provider.calculatePosition(row, window, LayoutDirection.Ltr, menu))
        assertEquals(IntOffset(16, 154), provider.calculatePosition(row, window, LayoutDirection.Rtl, menu))
        val touch = TouchMenuPositionProvider(IntOffset(200, 24), margin = 8)
        assertEquals(IntOffset(56, 122), touch.calculatePosition(row, window, LayoutDirection.Rtl, menu))
    }
}
