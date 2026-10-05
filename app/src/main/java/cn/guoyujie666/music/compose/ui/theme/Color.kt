package cn.guoyujie666.music.compose.ui.theme

import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

// === Material 3 Express Color Palette ===
// Based on the original app's "green" theme as default

// Primary - Green family (matching the original app's #4CAF50)
val Green40 = Color(0xFF388E3C)
val GreenOn40 = Color(0xFFFFFFFF)
val GreenContainer40 = Color(0xFFC8E6C9)
val GreenOnContainer40 = Color(0xFF1B5E20)
val Green20 = Color(0xFFA5D6A7)
val GreenOn20 = Color(0xFF003300)
val GreenContainer20 = Color(0xFF2E7D32)
val GreenOnContainer20 = Color(0xFFC8E6C9)

// Secondary - Blue Grey
val Secondary40 = Color(0xFF546E7A)
val SecondaryOn40 = Color(0xFFFFFFFF)
val SecondaryContainer40 = Color(0xFFCFD8DC)
val SecondaryOnContainer40 = Color(0xFF263238)
val Secondary20 = Color(0xFF90A4AE)
val SecondaryOn20 = Color(0xFF1A2327)
val SecondaryContainer20 = Color(0xFF37474F)
val SecondaryOnContainer20 = Color(0xFFCFD8DC)

// Tertiary - Orange
val Tertiary40 = Color(0xFFEF6C00)
val TertiaryOn40 = Color(0xFFFFFFFF)
val TertiaryContainer40 = Color(0xFFFFE0B2)
val TertiaryOnContainer40 = Color(0xFFE65100)
val Tertiary20 = Color(0xFFFFB74D)
val TertiaryOn20 = Color(0xFF3E1600)
val TertiaryContainer20 = Color(0xFFE65100)
val TertiaryOnContainer20 = Color(0xFFFFE0B2)

// Error
val Error40 = Color(0xFFD32F2F)
val ErrorOn40 = Color(0xFFFFFFFF)
val ErrorContainer40 = Color(0xFFFFCDD2)
val ErrorOnContainer40 = Color(0xFFB71C1C)
val Error20 = Color(0xFFEF9A9A)
val ErrorOn20 = Color(0xFF690005)
val ErrorContainer20 = Color(0xFF93000A)
val ErrorOnContainer20 = Color(0xFFFFDAD6)

// Neutral - Grey palette
val Grey50 = Color(0xFFFAFAFA)
val Grey100 = Color(0xFFF5F5F5)
val Grey200 = Color(0xFFEEEEEE)
val Grey300 = Color(0xFFE0E0E0)
val Grey400 = Color(0xFFBDBDBD)
val Grey500 = Color(0xFF9E9E9E)
val Grey600 = Color(0xFF757575)
val Grey700 = Color(0xFF616161)
val Grey800 = Color(0xFF424242)
val Grey900 = Color(0xFF212121)
val Grey950 = Color(0xFF121212)

// Surface colors for dark theme
val SurfaceDark = Color(0xFF1C1B1F)
val SurfaceVariantDark = Color(0xFF2D2D2D)
val BackgroundDark = Color(0xFF121212)

/** Light-only Purple fallback used below Android 12. Every UI color comes from M3 roles. */
val PurpleFallbackLightColorScheme = lightColorScheme(
    primary = Color(0xFF6750A4),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFEADDFF),
    onPrimaryContainer = Color(0xFF21005D),
    secondary = Color(0xFF635A75),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE8DEF8),
    onSecondaryContainer = Color(0xFF1D192B),
    tertiary = Color(0xFF7D5260),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFD8E4),
    onTertiaryContainer = Color(0xFF31111D),
    background = Color(0xFFFEF7FF),    onBackground = Color(0xFF1D1B20),    surface = Color(0xFFFEF7FF),
    onSurface = Color(0xFF1D1B20),
    surfaceVariant = Color(0xFFE7E0EC),
    onSurfaceVariant = Color(0xFF49454F),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF7F2FA),
    surfaceContainer = Color(0xFFF3EDF7),
    surfaceContainerHigh = Color(0xFFECE6F0),
    surfaceContainerHighest = Color(0xFFE6E0E9),
    outline = Color(0xFF79747E),
    outlineVariant = Color(0xFFCAC4D0),
    inverseSurface = Color(0xFF322F35),
    inverseOnSurface = Color(0xFFF5EFF7),
    inversePrimary = Color(0xFFD0BCFF),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B)
)
