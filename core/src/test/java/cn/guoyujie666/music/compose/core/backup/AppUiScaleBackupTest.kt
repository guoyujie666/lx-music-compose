package cn.guoyujie666.music.compose.core.backup

import cn.guoyujie666.music.compose.core.model.AppFontSize
import cn.guoyujie666.music.compose.core.model.AppSetting
import cn.guoyujie666.music.compose.core.model.AppUiScale
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

class AppUiScaleBackupTest {
    @Test fun missingScaleInOlderBackupsDefaultsTo100WithoutLosingFont() {
        val old = Json { ignoreUnknownKeys = true }.decodeAppSettings(
            Json.parseToJsonElement("""{"appearance.fontSize":"extra_large"}""").jsonObject,
        )
        assertEquals(100, old.appUiScalePercent)
        assertEquals(AppFontSize.ExtraLarge, old.appFontSize)
        val explicit = AppSetting(appFontSize = AppFontSize.ExtraLarge, appUiScalePercent = 113)
        val encoded = Json.encodeToJsonElement(AppSetting.serializer(), explicit).jsonObject
        val restored = Json.decodeAppSettings(encoded)
        assertEquals(113, restored.appUiScalePercent)
        assertEquals(AppFontSize.ExtraLarge, restored.appFontSize)
    }

    @Test fun scaleClampsExtremeOrMissingPreferences() {
        assertEquals(100, AppUiScale.normalize(null))
        assertEquals(80, AppUiScale.normalize(Int.MIN_VALUE))
        assertEquals(120, AppUiScale.normalize(Int.MAX_VALUE))
        assertEquals(107, AppUiScale.normalize(107))
    }
}
