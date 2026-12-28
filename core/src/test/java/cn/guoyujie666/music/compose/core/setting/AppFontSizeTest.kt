package cn.guoyujie666.music.compose.core.setting

import cn.guoyujie666.music.compose.core.backup.decodeAppSettings
import cn.guoyujie666.music.compose.core.model.AppSetting
import cn.guoyujie666.music.compose.core.model.AppFontSize
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppFontSizeTest {
    @Test fun legacyAndInvalidPreferenceFollowSystem() {
        assertNull(AppFontSize.System.scale)
        assertEquals(AppFontSize.System, AppSetting().appFontSize)
        assertEquals(AppFontSize.System, AppFontSize.fromStorage(null))
        assertEquals(AppFontSize.System, AppFontSize.fromStorage("invalid"))
        assertEquals(AppFontSize.System, Json.decodeAppSettings(Json.parseToJsonElement("{}").jsonObject).appFontSize)
    }

    @Test fun presetsAreStableAndIndependentOfLyricSettings() {
        val json = Json { encodeDefaults = true }
        AppFontSize.entries.forEach { preset ->
            val original = AppSetting(appFontSize = preset, lyricFontSize = 23, transFontSize = 15)
            val document = json.encodeToJsonElement(AppSetting.serializer(), original).jsonObject
            assertEquals(preset, AppFontSize.fromStorage(preset.storageValue))
            assertEquals(original, json.decodeAppSettings(document))
            assertEquals(23, original.lyricFontSize)
            assertEquals(15, original.transFontSize)
        }
        val explicit = AppFontSize.entries.mapNotNull { it.scale }
        assertTrue(explicit.zipWithNext().all { (a, b) -> a < b })
        assertEquals(1f, AppFontSize.Normal.scale!!, 0f)
    }
}
