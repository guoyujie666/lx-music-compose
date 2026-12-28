package cn.guoyujie666.music.compose.ui.home.tabs

import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import cn.guoyujie666.music.compose.core.setting.normalizePlaylistGridColumns

/**
 * The old adaptive card sizing stays intact by default. Explicit choices are
 * capped only for very narrow windows, so a normal 360dp phone fits 3 cards.
 */
internal fun playlistGridCells(columns: Int): GridCells =
    when (val requested = normalizePlaylistGridColumns(columns)) {
        0 -> GridCells.Adaptive(130.dp)
        else -> PreferredPlaylistColumns(requested)
    }

internal fun fittingPlaylistColumns(requested: Int, available: Int, spacing: Int, min: Int): Int {
    val fitting = ((available + spacing) / (min + spacing).coerceAtLeast(1)).coerceAtLeast(1)
    return requested.coerceAtLeast(1).coerceAtMost(fitting)
}

private data class PreferredPlaylistColumns(val requested: Int) : GridCells {
    override fun Density.calculateCrossAxisCellSizes(availableSize: Int, spacing: Int): List<Int> {
        val count = fittingPlaylistColumns(requested, availableSize, spacing, 88.dp.roundToPx())
        return with(GridCells.Fixed(count)) { calculateCrossAxisCellSizes(availableSize, spacing) }
    }
}
