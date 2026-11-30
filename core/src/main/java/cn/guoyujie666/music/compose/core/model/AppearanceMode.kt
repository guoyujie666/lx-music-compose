package cn.guoyujie666.music.compose.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class AppearanceMode(val storageValue: String) {
    @SerialName("system") System("system"),
    @SerialName("light") Light("light"),
    @SerialName("dark") Dark("dark");

    fun isDark(systemDark: Boolean): Boolean = when (this) {
        System -> systemDark
        Light -> false
        Dark -> true
    }

    internal companion object {
        const val SETTING_KEY = "appearance.mode"
        const val LEGACY_AUTO_KEY = "common.isAutoTheme"
        const val LEGACY_THEME_KEY = "theme.id"

        fun fromStorage(value: String?) = entries.firstOrNull { it.storageValue == value } ?: System

        fun fromLegacy(autoTheme: Boolean?, themeId: String?): AppearanceMode = when {
            autoTheme != false -> System
            themeId == "black" -> Dark
            else -> Light
        }
    }
}
