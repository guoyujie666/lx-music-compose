package cn.guoyujie666.music.compose.core.backup

import cn.guoyujie666.music.compose.core.model.AppSetting
import cn.guoyujie666.music.compose.core.model.AppearanceMode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

/** Read older backups without restoring their retired palettes or background options. */
internal fun Json.decodeAppSettings(data: JsonObject): AppSetting {
    val key = AppearanceMode.SETTING_KEY
    val mode = if (key in data) {
        AppearanceMode.fromStorage((data[key] as? JsonPrimitive)?.contentOrNull)
    } else {
        AppearanceMode.fromLegacy(
            (data[AppearanceMode.LEGACY_AUTO_KEY] as? JsonPrimitive)?.booleanOrNull,
            (data[AppearanceMode.LEGACY_THEME_KEY] as? JsonPrimitive)?.contentOrNull,
        )
    }
    return decodeFromJsonElement(
        AppSetting.serializer(),
        JsonObject(data + (key to JsonPrimitive(mode.storageValue))),
    )
}
