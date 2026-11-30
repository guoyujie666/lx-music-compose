package cn.guoyujie666.music.compose.core.setting

import androidx.datastore.core.DataMigration
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import cn.guoyujie666.music.compose.core.model.AppearanceMode

internal val APPEARANCE_MODE_KEY = stringPreferencesKey(AppearanceMode.SETTING_KEY)

internal object AppearancePreferenceMigration : DataMigration<Preferences> {
    private val legacyAutoKey = booleanPreferencesKey(AppearanceMode.LEGACY_AUTO_KEY)
    private val legacyThemeKey = stringPreferencesKey(AppearanceMode.LEGACY_THEME_KEY)
    private val retiredKeys = listOf(
        legacyAutoKey,
        legacyThemeKey,
        stringPreferencesKey("theme.lightId"),
        stringPreferencesKey("theme.darkId"),
        booleanPreferencesKey("theme.hideBgDark"),
        booleanPreferencesKey("theme.dynamicBg"),
        booleanPreferencesKey("theme.fontShadow"),
    )

    override suspend fun shouldMigrate(currentData: Preferences): Boolean =
        retiredKeys.any { it in currentData }

    override suspend fun migrate(currentData: Preferences): Preferences =
        currentData.toMutablePreferences().apply {
            if (APPEARANCE_MODE_KEY !in this) {
                this[APPEARANCE_MODE_KEY] = AppearanceMode.fromLegacy(this[legacyAutoKey], this[legacyThemeKey]).storageValue
            }
            retiredKeys.forEach { remove(it) }
        }.toPreferences()

    override suspend fun cleanUp() = Unit
}
