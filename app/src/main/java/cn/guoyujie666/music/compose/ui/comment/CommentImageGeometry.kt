package cn.guoyujie666.music.compose.ui.comment

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import kotlin.math.min

internal const val MAX_COMMENT_IMAGE_ZOOM = 5f

internal data class CommentImageZoom(val scale: Float = 1f, val offset: Offset = Offset.Zero) {
    fun clamped(fitted: Rect, viewport: Size): CommentImageZoom {
        val maxX = ((fitted.width * scale - viewport.width) / 2f).coerceAtLeast(0f)
        val maxY = ((fitted.height * scale - viewport.height) / 2f).coerceAtLeast(0f)
        val x = if (maxX == 0f) 0f else offset.x.coerceIn(-maxX, maxX)
        val y = if (maxY == 0f) 0f else offset.y.coerceIn(-maxY, maxY)
        return copy(offset = Offset(x, y))
    }

    fun transform(fitted: Rect, viewport: Size, pivot: Offset, magnification: Float, pan: Offset): CommentImageZoom {
        val nextScale = (scale * magnification).coerceIn(1f, MAX_COMMENT_IMAGE_ZOOM)
        val factor = nextScale / scale
        val nextOffset = offset * factor + (fitted.center - pivot) * (factor - 1f) + pan
        return CommentImageZoom(nextScale, nextOffset).clamped(fitted, viewport)
    }

    fun rect(fitted: Rect, viewport: Size): Rect {
        val center = fitted.center + clamped(fitted, viewport).offset
        val halfSize = Offset(fitted.width, fitted.height) * (scale / 2f)
        return Rect(center - halfSize, center + halfSize)
    }
}

internal fun fitCommentImage(bounds: Rect, aspect: Float): Rect {
    val width = min(bounds.width, bounds.height * aspect)
    val height = width / aspect
    val halfSize = Offset(width, height) / 2f
    return Rect(bounds.center - halfSize, bounds.center + halfSize)
}

internal data class CommentImageBounds(val image: Rect, val visible: Rect) {
    fun relativeTo(origin: Offset): CommentImageBounds = CommentImageBounds(
        image.translate(-origin), visible.translate(-origin)
    )
}

internal data class CommentImageFrame(val image: Rect, val clip: Rect, val alpha: Float)

internal fun commentImageFrame(
    source: CommentImageBounds?, viewport: Rect, opened: Rect, reveal: Float
): CommentImageFrame {
    val fraction = reveal.coerceIn(0f, 1f)
    if (source != null && !source.visible.isEmpty) {
        return CommentImageFrame(
            lerp(source.image, opened, fraction), lerp(source.visible, viewport, fraction), 1f
        )
    }
    // The row may be gone after a song change. Fade in place rather than return to an unrelated row.
    val center = opened.center
    val smaller = Rect(lerp(center, opened.topLeft, 0.85f), lerp(center, opened.bottomRight, 0.85f))
    return CommentImageFrame(lerp(smaller, opened, fraction), viewport, fraction)
}

internal fun predictiveImageReveal(startReveal: Float, backProgress: Float): Float =
    startReveal.coerceIn(0f, 1f) * (1f - backProgress.coerceIn(0f, 1f))
