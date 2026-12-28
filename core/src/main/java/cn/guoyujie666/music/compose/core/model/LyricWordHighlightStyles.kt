package cn.guoyujie666.music.compose.core.model

object LyricWordHighlightStyles {
    const val FADE = "fade"
    const val SWEEP = "sweep"
    const val FEATHERED_SWEEP = "feathered_sweep"
    const val DEFAULT = FADE

    fun normalize(value: String): String = when (value) {
        FADE, SWEEP -> value
        FEATHERED_SWEEP -> SWEEP
        else -> FADE
    }
}
