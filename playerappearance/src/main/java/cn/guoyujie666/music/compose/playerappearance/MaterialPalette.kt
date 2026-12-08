package cn.guoyujie666.music.compose.playerappearance

import android.content.Context
import android.os.Build
import com.materialkolor.dynamiccolor.ColorSpec
import com.materialkolor.dynamiccolor.DynamicScheme
import com.materialkolor.hct.Hct
import com.materialkolor.scheme.SchemeContent
import com.materialkolor.scheme.SchemeExpressive
import com.materialkolor.scheme.SchemeFidelity
import com.materialkolor.scheme.SchemeFruitSalad
import com.materialkolor.scheme.SchemeMonochrome
import com.materialkolor.scheme.SchemeNeutral
import com.materialkolor.scheme.SchemeRainbow
import com.materialkolor.scheme.SchemeTonalSpot
import com.materialkolor.scheme.SchemeVibrant

const val LxFallbackThemeSeed: Int = 0xFF5266B3.toInt()

fun lxSystemThemeSeed(context: Context): Int = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
    context.getColor(android.R.color.system_accent1_500)
} else {
    LxFallbackThemeSeed
}

// Names mirror the serialized phone styles; the Wear default uses the same tonal-spot palette.
enum class LxColorVariant { TonalSpot, Neutral, Vibrant, Expressive, Rainbow, FruitSalad, Monochrome, Fidelity, Content }

fun lxMaterialScheme(
    seed: Int,
    darkTheme: Boolean,
    variant: LxColorVariant = LxColorVariant.TonalSpot,
    useSpec2025: Boolean = true,
): DynamicScheme {
    val source = Hct.fromInt(seed)
    val standard = if (useSpec2025) ColorSpec.SpecVersion.SPEC_2025 else ColorSpec.SpecVersion.SPEC_2021
    return when (variant) {
        LxColorVariant.TonalSpot -> SchemeTonalSpot(source, darkTheme, 0.0, standard)
        LxColorVariant.Neutral -> SchemeNeutral(source, darkTheme, 0.0, standard)
        LxColorVariant.Vibrant -> SchemeVibrant(source, darkTheme, 0.0, standard)
        LxColorVariant.Expressive -> SchemeExpressive(source, darkTheme, 0.0, standard)
        LxColorVariant.Rainbow -> SchemeRainbow(source, darkTheme, 0.0)
        LxColorVariant.FruitSalad -> SchemeFruitSalad(source, darkTheme, 0.0)
        LxColorVariant.Monochrome -> SchemeMonochrome(source, darkTheme, 0.0)
        LxColorVariant.Fidelity -> SchemeFidelity(source, darkTheme, 0.0)
        LxColorVariant.Content -> SchemeContent(source, darkTheme, 0.0)
    }
}
