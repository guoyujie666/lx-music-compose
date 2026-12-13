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
import cn.guoyujie666.music.compose.core.model.ThemeColorSettings
import cn.guoyujie666.music.compose.playerappearance.LxFallbackThemeSeed
import cn.guoyujie666.music.compose.playerappearance.lxSystemThemeSeed

internal val LocalThemeColors = compositionLocalOf { ThemeColorSettings() }
internal val LocalThemeIsDark = compositionLocalOf { false }
internal val LocalSystemThemeSeed = compositionLocalOf { LxFallbackThemeSeed }

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LxMusicTheme(
    darkTheme: Boolean,
    colorSettings: ThemeColorSettings = ThemeColorSettings(),
    artworkSeed: Int? = null,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val systemSeed = remember(context, configuration) { lxSystemThemeSeed(context) }
    val seed = colorSettings.appSeed(artworkSeed, systemSeed)
    val style = colorSettings.style
    val spec = colorSettings.effectiveSpec
    val colors = remember(seed, darkTheme, style, spec) { materialColorScheme(seed, darkTheme, style, spec) }
    CompositionLocalProvider(
        LocalThemeColors provides colorSettings,
        LocalThemeIsDark provides darkTheme,
        LocalSystemThemeSeed provides systemSeed,
    ) {
        MaterialExpressiveTheme(colorScheme = colors, motionScheme = MotionScheme.expressive(), content = content)
    }
}
