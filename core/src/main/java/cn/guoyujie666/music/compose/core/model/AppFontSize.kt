package cn.guoyujie666.music.compose.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Fixed presets override Android's font scale, while System preserves it unchanged. */
@Serializable
enum class AppFontSize(val storageValue: String, val scale: Float?) {
    @SerialName("system") System("system", null),
    @SerialName("small") Small("small", 0.85f),
    @SerialName("normal") Normal("normal", 1f),
    @SerialName("large") Large("large", 1.15f),
    @SerialName("extra_large") ExtraLarge("extra_large", 1.3f);

    companion object {
        const val SETTING_KEY = "appearance.fontSize"
        fun fromStorage(value: String?) = entries.firstOrNull { it.storageValue == value } ?: System
    }
}
