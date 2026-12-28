package cn.guoyujie666.music.compose.ui.home.tabs

import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistGridCellsTest {
    private fun sizes(cells: GridCells, width: Int, fontScale: Float = 1f): List<Int> =
        with(cells) { Density(1f, fontScale).calculateCrossAxisCellSizes(width, 12) }

    @Test fun adaptiveIsOriginal() {
        assertEquals(sizes(GridCells.Adaptive(130.dp), 328), sizes(playlistGridCells(0), 328))
        assertEquals(sizes(playlistGridCells(0), 844), sizes(playlistGridCells(99), 844))
    }

    @Test fun explicitThreeFitsNormalPhoneEvenWithLargeText() {
        for (fontScale in listOf(1f, 1.3f, 2f)) {
            val widths = sizes(playlistGridCells(3), 328, fontScale)
            assertEquals(3, widths.size)
            assertEquals(328, widths.sum() + 24)
            assertTrue(widths.all { it >= 88 })
        }
    }

    @Test fun explicitTwoAndNarrowFallback() {
        assertEquals(2, sizes(playlistGridCells(2), 328).size)
        assertEquals(2, sizes(playlistGridCells(3), 220).size)
        assertEquals(1, sizes(playlistGridCells(3), 150).size)
        assertEquals(3, sizes(playlistGridCells(3), 900).size)
    }
}
