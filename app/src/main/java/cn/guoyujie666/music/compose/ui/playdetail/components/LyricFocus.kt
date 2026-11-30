package cn.guoyujie666.music.compose.ui.playdetail.components

import kotlin.math.abs
import kotlin.math.roundToInt

internal enum class LyricFocusTier(val blurDp: Float, val opacity: Float) {
    CURRENT(0f, 1f),
    NEIGHBOR(0.55f, 0.94f),
    NEAR(1.35f, 0.84f),
    SOFT(2.9f, 0.71f),
    DISTANT(5.2f, 0.56f),
    PERIPHERY(7.2f, 0.44f)
}

/** The same tiers on both sides keep long lines and translations in the same focus band. */
internal fun lyricFocusTier(index: Int, focusIndex: Int, browsing: Boolean = false): LyricFocusTier = when {
    browsing -> LyricFocusTier.CURRENT
    else -> when (abs(index.toLong() - focusIndex.toLong())) {
        0L -> LyricFocusTier.CURRENT
        1L -> LyricFocusTier.NEIGHBOR
        2L, 3L -> LyricFocusTier.NEAR
        4L, 5L -> LyricFocusTier.SOFT
        6L, 7L -> LyricFocusTier.DISTANT
        else -> LyricFocusTier.PERIPHERY
    }
}

internal fun lyricPreviewProgress(index: Int, lineCount: Int): Float =
    if (lineCount < 2) 0f else index.coerceIn(0, lineCount - 1).toFloat() / (lineCount - 1)

internal fun lyricPreviewIndex(progress: Float, lineCount: Int): Int =
    if (lineCount < 2) 0 else (progress.coerceIn(0f, 1f) * (lineCount - 1)).roundToInt()
