package cn.guoyujie666.music.compose.ui.playdetail.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricFocusTest {
    @Test fun currentAndNearbyLinesStayReadableOnBothSides() {
        assertEquals(LyricFocusTier.CURRENT, lyricFocusTier(10, 10))
        assertEquals(0f, lyricFocusTier(10, 10).blurDp, 0f)
        assertEquals(1f, lyricFocusTier(10, 10).opacity, 0f)
        assertEquals(LyricFocusTier.NEIGHBOR, lyricFocusTier(9, 10))
        assertEquals(LyricFocusTier.NEIGHBOR, lyricFocusTier(11, 10))
        assertEquals(LyricFocusTier.NEAR, lyricFocusTier(8, 10))
        assertEquals(LyricFocusTier.NEAR, lyricFocusTier(12, 10))
    }

    @Test fun distantRowsProgressivelyBlurAndDimWithABoundedMaximum() {
        assertEquals(LyricFocusTier.NEAR, lyricFocusTier(7, 10))
        assertEquals(LyricFocusTier.NEAR, lyricFocusTier(13, 10))
        assertEquals(LyricFocusTier.SOFT, lyricFocusTier(6, 10))
        assertEquals(LyricFocusTier.SOFT, lyricFocusTier(14, 10))
        val bands = listOf(0, 1, 2, 4, 6, 8).map { lyricFocusTier(it, 0) }
        bands.zipWithNext().forEach { (a, b) ->
            assertTrue(a.blurDp < b.blurDp)
            assertTrue(a.opacity > b.opacity)
        }
        assertEquals(bands.last(), lyricFocusTier(900, 0))
    }

    @Test fun manualBrowseKeepsAllTextLegible() {
        assertEquals(LyricFocusTier.CURRENT, lyricFocusTier(180, 2, browsing = true))
    }

    @Test fun previewMovesRelativeToCurrentLineAndClampsAtTheEnds() {
        val start = lyricPreviewProgress(37, 140)
        assertEquals(37, lyricPreviewIndex(start, 140))
        assertEquals(0, lyricPreviewIndex(start - 2f, 140))
        assertEquals(139, lyricPreviewIndex(start + 2f, 140))
        assertEquals(0, lyricPreviewIndex(1f, 1))
        assertEquals(0f, lyricPreviewProgress(0, 0), 0f)
    }
}
