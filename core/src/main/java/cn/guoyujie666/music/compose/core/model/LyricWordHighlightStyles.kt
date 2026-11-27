package cn.guoyujie666.music.compose.core.model

object LyricWordHighlightStyles {
    const val FADE = "fade"
    const val SWEEP = "sweep"

    fun normalize(value: String): String = when (value) {
        FADE, SWEEP -> value
        else -> FADE
    }
}
