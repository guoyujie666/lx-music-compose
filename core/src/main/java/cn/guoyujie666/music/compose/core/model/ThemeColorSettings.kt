package cn.guoyujie666.music.compose.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class ThemeColorSource(val seedArgb: Int?) {
    System(null),
    Coral(0xFFB75143.toInt()),
    Rose(0xFFB64D69.toInt()),
    Orchid(0xFF9059A3.toInt()),
    Indigo(0xFF5266B3.toInt()),
    Ocean(0xFF167D9B.toInt()),
    Jade(0xFF238264.toInt()),
    Amber(0xFFB76920.toInt()),
}

@Serializable
enum class ThemeColorStyle(val supportsSpec2025: Boolean = false) {
    TonalSpot(supportsSpec2025 = true),
    Neutral(supportsSpec2025 = true),
    Vibrant(supportsSpec2025 = true),
    Expressive(supportsSpec2025 = true),
    Rainbow,
    FruitSalad,
    Monochrome,
    Fidelity,
    Content,
}

@Serializable
enum class ThemeColorSpec { SPEC_2021, SPEC_2025 }

@Serializable
enum class PlayerBackgroundMode {
    /** Static album artwork with user-adjustable Gaussian blur strength. */
    StaticBlur,
    /** Animated AGSL fluid gradient mesh driven by 6 extracted cover colors (API 33+, Canvas fallback below). */
    FluidAgsl,
}

@Serializable
data class ThemeColorSettings(
    val source: ThemeColorSource = ThemeColorSource.System,
    val style: ThemeColorStyle = ThemeColorStyle.TonalSpot,
    val spec: ThemeColorSpec = ThemeColorSpec.SPEC_2025,
    val coverColorsEnabled: Boolean = true,
    val dynamicBackground: Boolean = false,
    val shareBackground: Boolean = false,
    val dynamicCoverColors: Boolean = false,
    val backgroundMode: PlayerBackgroundMode = PlayerBackgroundMode.FluidAgsl,
    val staticBlurStrength: Float = 0.5f,
) {
    val usesSharedBackground: Boolean get() = dynamicBackground && shareBackground
    val usesDynamicCoverColors: Boolean get() = dynamicBackground && dynamicCoverColors
    fun appSeed(artworkSeed: Int?, systemSeed: Int): Int =
        artworkSeed?.takeIf { usesDynamicCoverColors } ?: source.seedArgb ?: systemSeed

    val effectiveSpec: ThemeColorSpec get() = if (style.supportsSpec2025) spec else ThemeColorSpec.SPEC_2021

    internal companion object {
        const val SETTING_KEY = "appearance.colors"
    }
}
