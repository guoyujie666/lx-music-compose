package cn.guoyujie666.music.compose.ui.theme

import android.os.Build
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

private const val fallbackThemeSeed = 0xFF5266B3.toInt()

internal val LocalThemeColors = compositionLocalOf { ThemeColorSettings() }
internal val LocalThemeIsDark = compositionLocalOf { false }
internal val LocalSystemThemeSeed = compositionLocalOf { fallbackThemeSeed }

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LxMusicTheme(
    darkTheme: Boolean,
    colorSettings: ThemeColorSettings = ThemeColorSettings(),
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val systemSeed = remember(context, configuration) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getColor(android.R.color.system_accent1_500)
        } else {
            fallbackThemeSeed
        }
    }
    val seed = colorSettings.source.seedArgb ?: systemSeed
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
