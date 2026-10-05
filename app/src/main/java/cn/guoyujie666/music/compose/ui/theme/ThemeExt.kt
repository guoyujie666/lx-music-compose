package cn.guoyujie666.music.compose.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.ui.graphics.Color
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamicColorScheme
import com.materialkolor.dynamiccolor.ColorSpec

@Stable
fun expressiveColorScheme(
    seedColor: Color,
    isDark: Boolean,
    contrastLevel: Double = 0.0
): ColorScheme = dynamicColorScheme(
    seedColor = seedColor,
    isDark = isDark,
    style = PaletteStyle.Expressive,
    contrastLevel = contrastLevel,
    specVersion = ColorSpec.SpecVersion.SPEC_2025
)

@Composable
fun ColorScheme.animated(): ColorScheme {
    @Composable
    fun animatedColor(color: Color): Color = animateColorAsState(
        targetValue = color,
        animationSpec = spring(),
        label = "theme_color"
    ).value

    return ColorScheme(
        primary = animatedColor(primary),
        onPrimary = animatedColor(onPrimary),
        primaryContainer = animatedColor(primaryContainer),
        onPrimaryContainer = animatedColor(onPrimaryContainer),
        inversePrimary = animatedColor(inversePrimary),
        secondary = animatedColor(secondary),
        onSecondary = animatedColor(onSecondary),
        secondaryContainer = animatedColor(secondaryContainer),
        onSecondaryContainer = animatedColor(onSecondaryContainer),
        tertiary = animatedColor(tertiary),
        onTertiary = animatedColor(onTertiary),
        tertiaryContainer = animatedColor(tertiaryContainer),
        onTertiaryContainer = animatedColor(onTertiaryContainer),
        background = animatedColor(background),
        onBackground = animatedColor(onBackground),
        surface = animatedColor(surface),
        onSurface = animatedColor(onSurface),
        surfaceVariant = animatedColor(surfaceVariant),
        onSurfaceVariant = animatedColor(onSurfaceVariant),
        surfaceTint = animatedColor(surfaceTint),
        inverseSurface = animatedColor(inverseSurface),
        inverseOnSurface = animatedColor(inverseOnSurface),
        error = animatedColor(error),
        onError = animatedColor(onError),
        errorContainer = animatedColor(errorContainer),
        onErrorContainer = animatedColor(onErrorContainer),
        outline = animatedColor(outline),
        outlineVariant = animatedColor(outlineVariant),
        scrim = animatedColor(scrim),
        surfaceBright = animatedColor(surfaceBright),
        surfaceDim = animatedColor(surfaceDim),
        surfaceContainer = animatedColor(surfaceContainer),
        surfaceContainerHigh = animatedColor(surfaceContainerHigh),
        surfaceContainerHighest = animatedColor(surfaceContainerHighest),
        surfaceContainerLow = animatedColor(surfaceContainerLow),
        surfaceContainerLowest = animatedColor(surfaceContainerLowest),
        primaryFixed = animatedColor(primaryFixed),
        primaryFixedDim = animatedColor(primaryFixedDim),
        onPrimaryFixed = animatedColor(onPrimaryFixed),
        onPrimaryFixedVariant = animatedColor(onPrimaryFixedVariant),
        secondaryFixed = animatedColor(secondaryFixed),
        secondaryFixedDim = animatedColor(secondaryFixedDim),
        onSecondaryFixed = animatedColor(onSecondaryFixed),
        onSecondaryFixedVariant = animatedColor(onSecondaryFixedVariant),
        tertiaryFixed = animatedColor(tertiaryFixed),
        tertiaryFixedDim = animatedColor(tertiaryFixedDim),
        onTertiaryFixed = animatedColor(onTertiaryFixed),
        onTertiaryFixedVariant = animatedColor(onTertiaryFixedVariant)
    )
}
