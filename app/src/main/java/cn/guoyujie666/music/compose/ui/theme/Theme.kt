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
import androidx.compose.ui.unit.FontScaling
import cn.guoyujie666.music.compose.core.model.AppFontSize
import cn.guoyujie666.music.compose.core.model.AppUiScale
import cn.guoyujie666.music.compose.core.model.ThemeColorSettings
import cn.guoyujie666.music.compose.playerappearance.LxFallbackThemeSeed
import cn.guoyujie666.music.compose.playerappearance.lxSystemThemeSeed

// Lyrics retain Android font scaling, but respect the independent interface density.
internal val LocalSystemTextDensity = compositionLocalOf<Density?> { null }
private val LocalNativeDensity = compositionLocalOf<Density?> { null }
internal val LocalAppUiScale = compositionLocalOf { AppUiScale.DEFAULT }

/** Preserve the real Android nonlinear sp↔dp conversion in system font mode. */
internal fun scaledSystemDensity(native: Density, percent: Int): Density {
    val normalized = AppUiScale.normalize(percent)
    if (normalized == AppUiScale.DEFAULT) return native
    return object : Density, FontScaling by native {
        override val density = native.density * normalized / 100f
    }
}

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
    uiScalePercent: Int = AppUiScale.DEFAULT,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val systemSeed = remember(context, configuration) { lxSystemThemeSeed(context) }
    val seed = colorSettings.appSeed(artworkSeed, systemSeed)
    val style = colorSettings.style
    val spec = colorSettings.effectiveSpec
    val colors = remember(seed, darkTheme, style, spec) { materialColorScheme(seed, darkTheme, style, spec) }
    val nativeDensity = LocalNativeDensity.current ?: LocalDensity.current
    val uiScale = AppUiScale.normalize(uiScalePercent)
    val systemDensity = remember(nativeDensity, uiScale) { scaledSystemDensity(nativeDensity, uiScale) }
    val textDensity = remember(systemDensity, appFontSize) {
        appFontSize.scale?.let { Density(systemDensity.density, it) } ?: systemDensity
    }
    CompositionLocalProvider(
        LocalNativeDensity provides nativeDensity,
        LocalSystemTextDensity provides systemDensity,
        LocalAppUiScale provides uiScale,
        LocalDensity provides textDensity,
        LocalThemeColors provides colorSettings,
        LocalThemeIsDark provides darkTheme,
        LocalSystemThemeSeed provides systemSeed,
    ) {
        MaterialExpressiveTheme(colorScheme = colors, motionScheme = MotionScheme.expressive(), content = content)
    }
}
