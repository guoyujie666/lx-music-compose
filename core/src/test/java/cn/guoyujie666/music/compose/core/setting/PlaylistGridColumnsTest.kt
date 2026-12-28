package cn.guoyujie666.music.compose.core.setting

import cn.guoyujie666.music.compose.core.backup.decodeAppSettings
import cn.guoyujie666.music.compose.core.model.AppSetting
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaylistGridColumnsTest {
    @Test fun legacyAndUnknownSettingsAreAdaptive() {
        assertEquals(0, AppSetting().listPlaylistGridColumns)
        assertEquals(0, Json.decodeAppSettings(Json.parseToJsonElement("{}").jsonObject).listPlaylistGridColumns)
        listOf(null, -1, 0, 1, 4, 99).forEach { assertEquals(0, normalizePlaylistGridColumns(it)) }
    }

    @Test fun fixedChoicesSurviveBackup() {
        val json = Json { encodeDefaults = true }
        listOf(2, 3).forEach { columns ->
            val original = AppSetting(listPlaylistGridColumns = columns)
            val document = json.encodeToJsonElement(AppSetting.serializer(), original).jsonObject
            assertEquals(columns, json.decodeAppSettings(document).listPlaylistGridColumns)
            assertEquals(columns, normalizePlaylistGridColumns(columns))
        }
    }
}
