package cn.guoyujie666.music.compose.ui.playdetail.components

import kotlin.math.abs
import kotlin.math.roundToLong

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

internal data class LyricGuideAnchor(val index: Int, val centerY: Float, val timeMs: Long)

internal data class LyricSeekPreview(val focusIndex: Int, val timeMs: Long)

internal fun lyricSeekPreview(y: Float, before: LyricGuideAnchor?, after: LyricGuideAnchor?): LyricSeekPreview? {
    val start = before ?: after ?: return null
    val end = after ?: start
    val distance = end.centerY - start.centerY
    val fraction = if (distance > 0) ((y - start.centerY) / distance).coerceIn(0f, 1f) else 0f
    val time = start.timeMs + ((end.timeMs - start.timeMs) * fraction.toDouble()).roundToLong()
    return LyricSeekPreview(if (fraction < 0.5f) start.index else end.index, time)
}
