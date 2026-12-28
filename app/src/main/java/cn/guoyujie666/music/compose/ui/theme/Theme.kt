package cn.guoyujie666.music.compose.ui.theme

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import cn.guoyujie666.music.compose.core.model.AppFontSize
import cn.guoyujie666.music.compose.core.model.ThemeColorSettings
import cn.guoyujie666.music.compose.playerappearance.LxFallbackThemeSeed
import cn.guoyujie666.music.compose.playerappearance.lxSystemThemeSeed

// Lyrics retain their original Android scale, independent of the app UI preset.
internal val LocalSystemTextDensity = compositionLocalOf<Density?> { null }

@Composable
internal fun WithSystemTextDensity(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalDensity provides (LocalSystemTextDensity.current ?: LocalDensity.current), content = content)
}

internal val LocalThemeColors = compositionLocalOf { ThemeColorSettings() }
internal val LocalThemeIsDark = compositionLocalOf { false }
internal val LocalSystemThemeSeed = compositionLocalOf { LxFallbackThemeSeed }

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LxMusicTheme(
    darkTheme: Boolean,
    colorSettings: ThemeColorSettings = ThemeColorSettings(),
    artworkSeed: Int? = null,
    appFontSize: AppFontSize = AppFontSize.System,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val systemSeed = remember(context, configuration) { lxSystemThemeSeed(context) }
    val seed = colorSettings.appSeed(artworkSeed, systemSeed)
    val style = colorSettings.style
    val spec = colorSettings.effectiveSpec
    val colors = remember(seed, darkTheme, style, spec) { materialColorScheme(seed, darkTheme, style, spec) }
    val systemDensity = LocalSystemTextDensity.current ?: LocalDensity.current
    val textDensity = remember(systemDensity, appFontSize) {
        // Keep dp/icon/touch target sizes unchanged; preserve Android's complete
        // density implementation in System mode (including its nonlinear font scaling).
        appFontSize.scale?.let { Density(systemDensity.density, it) } ?: systemDensity
    }
    CompositionLocalProvider(
        LocalSystemTextDensity provides systemDensity,
        LocalDensity provides textDensity,
        LocalThemeColors provides colorSettings,
        LocalThemeIsDark provides darkTheme,
        LocalSystemThemeSeed provides systemSeed,
    ) {
        MaterialExpressiveTheme(colorScheme = colors, motionScheme = MotionScheme.expressive(), content = content)
    }
}
