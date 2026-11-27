package cn.guoyujie666.music.compose.ui.comment

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CommentImagePreviewTest {
    private val viewport = Size(400f, 800f)
    private val screen = Rect(Offset.Zero, viewport)

    @Test fun fitKeepsImageCenteredAndPreservesAspectRatio() {
        assertEquals(Rect(0f, 300f, 400f, 500f), fitCommentImage(screen, 2f))
        assertEquals(Rect(40f, 0f, 360f, 800f), fitCommentImage(screen, 0.4f))
    }

    @Test fun zoomStaysAnchoredToThePinchCentroidAndCanReset() {
        val fitted = fitCommentImage(screen, 0.5f)
        val pivot = Offset(80f, 200f)
        val zoomed = CommentImageZoom().transform(fitted, viewport, pivot, 2f, Offset.Zero)
        assertEquals(2f, zoomed.scale, 0f)
        assertEquals(Offset(120f, 200f), zoomed.offset)
        val image = zoomed.rect(fitted, viewport)
        assertEquals(pivot.x, image.left + 0.2f * image.width, 0f)
        assertEquals(pivot.y, image.top + 0.25f * image.height, 0f)
        assertEquals(CommentImageZoom(), zoomed.transform(fitted, viewport, pivot, 0.1f, Offset.Zero))
    }

    @Test fun panIsClampedAndCannotMoveOnAxisSmallerThanScreen() {
        val fitted = fitCommentImage(screen, 2f)
        val zoomed = CommentImageZoom().transform(fitted, viewport, screen.center, 2f, Offset(900f, -900f))
        assertEquals(Offset(200f, 0f), zoomed.offset)
        assertEquals(5f, zoomed.transform(fitted, viewport, screen.center, 100f, Offset.Zero).scale, 0f)
    }

    @Test fun predictiveReturnReachesExactSourceAndClipsPartiallyVisibleThumbnail() {
        val origin = CommentImageBounds(Rect(52f, 87f, 172f, 207f), Rect(52f, 112f, 172f, 207f))
            .relativeTo(Offset(12f, 7f))
        val zoomed = Rect(-180f, -60f, 620f, 740f)
        val start = commentImageFrame(origin, screen, zoomed, predictiveImageReveal(1f, 0f))
        val mid = commentImageFrame(origin, screen, zoomed, predictiveImageReveal(1f, 0.5f))
        val end = commentImageFrame(origin, screen, zoomed, predictiveImageReveal(1f, 1f))
        assertEquals(zoomed, start.image)
        assertEquals(screen, start.clip)
        assertEquals((zoomed.left + origin.image.left) / 2, mid.image.left, 0f)
        assertEquals(origin.image, end.image)
        assertEquals(Rect(40f, 105f, 160f, 200f), end.clip)
        assertEquals(0.25f, predictiveImageReveal(0.5f, 0.5f), 0f)
    }

    @Test fun missingThumbnailFadesWithoutFlyingToAnotherRow() {
        val opened = Rect(0f, 200f, 400f, 600f)
        val end = commentImageFrame(null, screen, opened, 0f)
        assertEquals(0f, end.alpha, 0f)
        assertEquals(opened.center, end.image.center)
        assertEquals(opened, commentImageFrame(null, screen, opened, 1f).image)
    }

    @Test fun galleryMimeUsesImageBytesAndRejectsHtmlOrNonWebpRiff() {
        assertEquals(CommentImageFileType.JPEG, commentImageFileType(byteArrayOf(-1, -40, -1)))
        assertEquals(CommentImageFileType.PNG, commentImageFileType(byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10)))
        assertEquals(CommentImageFileType.GIF, commentImageFileType("GIF89a".encodeToByteArray()))
        assertEquals(CommentImageFileType.WEBP, commentImageFileType("RIFF0000WEBP".encodeToByteArray()))
        assertEquals(CommentImageFileType.AVIF, commentImageFileType("0000ftypavif".encodeToByteArray()))
        assertNull(commentImageFileType("RIFF0000WAVE".encodeToByteArray()))
        assertNull(commentImageFileType("<html>Not found".encodeToByteArray()))
    }
}
