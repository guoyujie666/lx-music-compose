@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package cn.guoyujie666.music.compose.ui.common

import androidx.compose.material3.DropdownMenuPopupPositionProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection

internal class TouchMenuPositionProvider(
    private val touchInAnchor: IntOffset?,
    private val margin: Int,
) : DropdownMenuPopupPositionProvider {
    override var transformOrigin by mutableStateOf(TransformOrigin.Center)
        private set

    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val ltr = layoutDirection == LayoutDirection.Ltr
        val point = touchInAnchor?.let { anchorBounds.topLeft + it }
            ?: IntOffset(if (ltr) anchorBounds.right else anchorBounds.left, anchorBounds.bottom)
        val desiredX = when {
            touchInAnchor == null && ltr -> point.x - popupContentSize.width
            touchInAnchor != null && !ltr -> point.x - popupContentSize.width
            else -> point.x
        }
        val above = point.y - margin
        val below = windowSize.height - margin - point.y
        val desiredY = if (popupContentSize.height <= below || below >= above) point.y else point.y - popupContentSize.height
        val x = fit(desiredX, popupContentSize.width, windowSize.width)
        val y = fit(desiredY, popupContentSize.height, windowSize.height)
        transformOrigin = TransformOrigin(
            (point.x - x).toFloat().div(popupContentSize.width.coerceAtLeast(1)).coerceIn(0f, 1f),
            (point.y - y).toFloat().div(popupContentSize.height.coerceAtLeast(1)).coerceIn(0f, 1f),
        )
        return IntOffset(x, y)
    }

    private fun fit(wanted: Int, content: Int, window: Int): Int {
        val inset = minOf(margin, (window - content).coerceAtLeast(0) / 2)
        return wanted.coerceIn(inset, (window - content - inset).coerceAtLeast(inset))
    }
}

/**
 * Positions the visible menu as before; the expanded native popup window
 * includes a transparent shadow gutter. Translate both placement and animation
 * pivot rather than shifting the visible surface or making it wider.
 */
internal class ShadowInsetMenuPositionProvider(
    private val delegate: DropdownMenuPopupPositionProvider,
    private val gutter: Int,
) : DropdownMenuPopupPositionProvider {
    override var transformOrigin by mutableStateOf(TransformOrigin.Center)
        private set

    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val insetX = gutter.coerceAtMost(popupContentSize.width / 2)
        val insetY = gutter.coerceAtMost(popupContentSize.height / 2)
        val visibleSize = IntSize(
            popupContentSize.width - 2 * insetX, popupContentSize.height - 2 * insetY,
        )
        val visiblePosition = delegate.calculatePosition(anchorBounds, windowSize, layoutDirection, visibleSize)
        val x = (visiblePosition.x - insetX).coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0))
        val y = (visiblePosition.y - insetY).coerceIn(0, (windowSize.height - popupContentSize.height).coerceAtLeast(0))
        val origin = delegate.transformOrigin
        transformOrigin = TransformOrigin(
            ((visiblePosition.x - x + origin.pivotFractionX * visibleSize.width) /
                popupContentSize.width.coerceAtLeast(1)).coerceIn(0f, 1f),
            ((visiblePosition.y - y + origin.pivotFractionY * visibleSize.height) /
                popupContentSize.height.coerceAtLeast(1)).coerceIn(0f, 1f),
        )
        return IntOffset(x, y)
    }
}
