package cn.guoyujie666.music.compose.ui.common

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

@Composable
internal fun settingsSwitchColors(): SwitchColors {
    val defaults = SwitchDefaults.colors()
    val primary = MaterialTheme.colorScheme.primary
    return remember(defaults, primary) {
        defaults.copy(
            // The checked thumb is onPrimary. Its paired foreground is primary;
            // the stock onPrimaryContainer icon can be nearly the same tone in SPEC_2025.
            checkedIconColor = readableSwitchIcon(defaults.checkedThumbColor, primary),
            uncheckedIconColor = readableSwitchIcon(defaults.uncheckedThumbColor, defaults.uncheckedIconColor),
        )
    }
}

internal fun readableSwitchIcon(thumb: Color, preferred: Color): Color {
    val thumbLuminance = thumb.luminance() + 0.05f
    val iconLuminance = preferred.luminance() + 0.05f
    val contrast = maxOf(thumbLuminance, iconLuminance) / minOf(thumbLuminance, iconLuminance)
    if (contrast >= 4.5f) return preferred

    val blackContrast = thumbLuminance / 0.05f
    val whiteContrast = 1.05f / thumbLuminance
    return if (blackContrast >= whiteContrast) Color.Black else Color.White
}
