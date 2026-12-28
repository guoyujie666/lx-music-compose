package cn.guoyujie666.music.compose.ui.common

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.unit.dp

/**
 * Apply Scaffold's top and horizontal insets to a scroll viewport, but put
 * its bottom inset inside the scroll content instead. The list can then
 * scroll and draw below the transparent system navigation bar while its
 * last item still settles safely above the navigation controls.
 *
 * Delegate rather than snapshot the values: Scaffold updates its padding
 * during measurement when a top bar collapses or window insets change.
 */
internal fun PaddingValues.withoutBottom(): PaddingValues =
    object : PaddingValues by this {
        override fun calculateBottomPadding() = 0.dp
    }
