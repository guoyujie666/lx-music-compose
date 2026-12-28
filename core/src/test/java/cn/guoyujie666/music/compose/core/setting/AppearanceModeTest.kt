package cn.guoyujie666.music.compose.core.setting

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import cn.guoyujie666.music.compose.core.backup.decodeAppSettings
import cn.guoyujie666.music.compose.core.model.AppSetting
import cn.guoyujie666.music.compose.core.model.AppearanceMode
import cn.guoyujie666.music.compose.core.model.ThemeColorSettings
import cn.guoyujie666.music.compose.core.model.ThemeColorSource
import cn.guoyujie666.music.compose.core.model.ThemeColorSpec
import cn.guoyujie666.music.compose.core.model.ThemeColorStyle
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppearanceModeTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val legacyAutoKey = booleanPreferencesKey("common.isAutoTheme")
    private val legacyThemeKey = stringPreferencesKey("theme.id")
    private val legacyBackgroundKey = booleanPreferencesKey("theme.dynamicBg")
    private val languageKey = stringPreferencesKey("common.langId")

    @Test
    fun systemUsesSystemNightModeAndExplicitModesOverrideIt() {
        assertFalse(AppearanceMode.System.isDark(systemDark = false))
        assertTrue(AppearanceMode.System.isDark(systemDark = true))
        assertFalse(AppearanceMode.Light.isDark(systemDark = true))
        assertTrue(AppearanceMode.Dark.isDark(systemDark = false))
    }

    @Test
    fun migrationMapsManualBlackToDarkAndRemovesOnlyRetiredKeys() = runBlocking {
        val before = preferencesOf(
            legacyAutoKey to false,
            legacyThemeKey to "black",
            legacyBackgroundKey to true,
            languageKey to "zh-tw",
        )
        assertTrue(AppearancePreferenceMigration.shouldMigrate(before))
        val after = AppearancePreferenceMigration.migrate(before)
        assertEquals(preferencesOf(APPEARANCE_MODE_KEY to "dark", languageKey to "zh-tw"), after)
        assertFalse(AppearancePreferenceMigration.shouldMigrate(after))
    }

    @Test
    fun migrationPreservesExistingModeAndHandlesUnsetOrLightLegacyOptions() = runBlocking {
        val explicit = preferencesOf(APPEARANCE_MODE_KEY to "light", legacyAutoKey to false, legacyThemeKey to "black")
        val follow = preferencesOf(legacyAutoKey to true, legacyThemeKey to "black")
        val light = preferencesOf(legacyAutoKey to false, legacyThemeKey to "green")
        assertEquals("light", AppearancePreferenceMigration.migrate(explicit)[APPEARANCE_MODE_KEY])
        assertEquals("system", AppearancePreferenceMigration.migrate(follow)[APPEARANCE_MODE_KEY])
        assertEquals("light", AppearancePreferenceMigration.migrate(light)[APPEARANCE_MODE_KEY])
        assertFalse(AppearancePreferenceMigration.shouldMigrate(preferencesOf()))
    }

    @Test
    fun backupsRoundTripNewModesAndIgnoreRetiredAppearanceOptions() {
        for (mode in AppearanceMode.entries) {
            val original = AppSetting(appearanceMode = mode, langId = "zh-tw")
            val encoded = json.encodeToJsonElement(AppSetting.serializer(), original).jsonObject
            assertTrue(encoded.keys.none { it.startsWith("theme.") || it == "common.isAutoTheme" })
            assertEquals(original, json.decodeAppSettings(encoded))
        }
    }

    @Test
    fun colorSettingsRoundTripAndLegacyBackupsUseSystemDefaults() {
        val preset = ThemeColorSettings(ThemeColorSource.Coral, ThemeColorStyle.Vibrant, ThemeColorSpec.SPEC_2021, false)
        val original = AppSetting(themeColors = preset)
        val encoded = json.encodeToJsonElement(AppSetting.serializer(), original).jsonObject
        assertEquals(preset, json.decodeAppSettings(encoded).themeColors)
        assertEquals(ThemeColorSettings(), json.decodeAppSettings(json.parseToJsonElement("{}").jsonObject).themeColors)
        assertEquals(ThemeColorSpec.SPEC_2021, preset.copy(style = ThemeColorStyle.Fidelity, spec = ThemeColorSpec.SPEC_2025).effectiveSpec)
    }

    @Test
    fun sharedArtworkRequiresDynamicBackgroundAndSurvivesBackup() {
        val original = ThemeColorSettings(coverColorsEnabled = false, dynamicBackground = true, shareBackground = true)
        val encoded = json.encodeToJsonElement(AppSetting.serializer(), AppSetting(themeColors = original)).jsonObject
        val restored = json.decodeAppSettings(encoded).themeColors
        assertEquals(original, restored)
        assertTrue(restored.usesSharedBackground)
        assertFalse(restored.copy(dynamicBackground = false).usesSharedBackground)
        assertFalse(restored.copy(shareBackground = false).usesSharedBackground)
        assertFalse(ThemeColorSettings().usesSharedBackground)
    }

    @Test
    fun dynamicCoverColorsPreserveThePresetAndRequireTheBackground() {
        val preset = ThemeColorSettings(source = ThemeColorSource.Coral, dynamicBackground = true, coverColorsEnabled = false)
        assertFalse(preset.usesDynamicCoverColors)
        val enabled = preset.copy(dynamicCoverColors = true)
        val encoded = json.encodeToJsonElement(AppSetting.serializer(), AppSetting(themeColors = enabled)).jsonObject
        val restored = json.decodeAppSettings(encoded).themeColors
        assertTrue(restored.usesDynamicCoverColors)
        assertEquals(42, restored.appSeed(42, 7))
        assertEquals(ThemeColorSource.Coral.seedArgb, restored.appSeed(null, 7))
        assertEquals(7, restored.copy(source = ThemeColorSource.System).appSeed(null, 7))
        val hidden = restored.copy(dynamicBackground = false)
        assertFalse(hidden.usesDynamicCoverColors)
        assertEquals(ThemeColorSource.Coral.seedArgb, hidden.appSeed(42, 7))
        assertEquals(preset, restored.copy(dynamicCoverColors = false))
    }

    @Test
    fun experimentalMeshDefaultsOffAndRoundTripsIndependentlyOfOtherAppearanceSettings() {
        val preset = ThemeColorSettings(source = ThemeColorSource.Coral, coverColorsEnabled = false,
            dynamicBackground = true, shareBackground = true, dynamicCoverColors = true)
        assertFalse(ThemeColorSettings().playerMeshGradientEnabled)
        val legacy = json.encodeToJsonElement(AppSetting.serializer(), AppSetting(themeColors = preset)).jsonObject
        assertEquals(preset, json.decodeAppSettings(legacy).themeColors)
        val enabled = preset.copy(playerMeshGradientEnabled = true)
        val encoded = json.encodeToJsonElement(AppSetting.serializer(), AppSetting(themeColors = enabled)).jsonObject
        val restored = json.decodeAppSettings(encoded).themeColors
        assertEquals(enabled, restored)
        assertTrue(restored.playerMeshGradientEnabled)
        assertEquals(preset, restored.copy(playerMeshGradientEnabled = false))
        assertTrue(restored.copy(dynamicBackground = false).playerMeshGradientEnabled)
        assertFalse(json.decodeAppSettings(json.parseToJsonElement("{}").jsonObject).themeColors.playerMeshGradientEnabled)
    }

    @Test
    fun backupReadsLegacyAppearanceAndFallsBackForUnknownMode() {
        fun decode(value: String) = json.decodeAppSettings(json.parseToJsonElement(value).jsonObject)
        assertEquals(AppearanceMode.System, decode("{}").appearanceMode)
        assertEquals(AppearanceMode.System, decode("""{"appearance.mode":"future"}""").appearanceMode)
        val migrated = decode("""{"common.isAutoTheme":false,"theme.id":"black","player.playbackRate":1.25}""")
        assertEquals(AppearanceMode.Dark, migrated.appearanceMode)
        assertEquals(1.25f, migrated.playbackRate)
        assertEquals(AppearanceMode.Light, decode("""{"appearance.mode":"light","common.isAutoTheme":false,"theme.id":"black"}""").appearanceMode)
    }
}
