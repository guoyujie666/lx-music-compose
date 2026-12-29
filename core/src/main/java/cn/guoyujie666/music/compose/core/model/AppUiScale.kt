package cn.guoyujie666.music.compose.core.model

/** Phone interface density, separate from its text-size preference. */
object AppUiScale {
    const val SETTING_KEY = "appearance.uiScalePercent"
    const val DEFAULT = 100
    const val MIN = 80
    const val MAX = 120

    fun normalize(percent: Int?): Int = (percent ?: DEFAULT).coerceIn(MIN, MAX)
}
