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

    @Test fun guideInterpolatesTimeWithoutSnappingToEitherRow() {
        val first = LyricGuideAnchor(3, 80f, 12_000)
        val second = LyricGuideAnchor(4, 160f, 16_000)

        assertEquals(LyricSeekPreview(3, 12_500), lyricSeekPreview(90f, first, second))
        assertEquals(LyricSeekPreview(4, 15_000), lyricSeekPreview(140f, first, second))
    }

    @Test fun guideUsesEndpointWithOnlyOneVisibleNeighbor() {
        val row = LyricGuideAnchor(5, 110f, 21_000)

        assertEquals(LyricSeekPreview(5, 21_000), lyricSeekPreview(10f, null, row))
        assertEquals(LyricSeekPreview(5, 21_000), lyricSeekPreview(250f, row, null))
        assertEquals(null, lyricSeekPreview(100f, null, null))
    }

    @Test fun identicalTimestampsKeepSeparateFocusRows() {
        val first = LyricGuideAnchor(5, 80f, 21_000)
        val second = LyricGuideAnchor(6, 160f, 21_000)

        assertEquals(LyricSeekPreview(5, 21_000), lyricSeekPreview(90f, first, second))
        assertEquals(LyricSeekPreview(6, 21_000), lyricSeekPreview(150f, first, second))
    }
}
