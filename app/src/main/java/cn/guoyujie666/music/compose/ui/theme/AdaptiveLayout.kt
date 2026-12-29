package cn.guoyujie666.music.compose.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration

/** Material 3 window size classes used by the main navigation shell. */
enum class WindowLayoutType { COMPACT, MEDIUM, EXPANDED }

data class WindowLayoutInfo(
    val type: WindowLayoutType,
    val isLandscape: Boolean,
    val showNavigationRail: Boolean
)

@Composable
fun rememberWindowLayoutInfo(): WindowLayoutInfo {
    val configuration = LocalConfiguration.current
    // Configuration describes the physical Android dp viewport. Responsive
    // layout thresholds should use the app's logical dp after scaling.
    val scale = LocalAppUiScale.current / 100f
    val width = configuration.screenWidthDp / scale
    val height = configuration.screenHeightDp / scale
    val type = when {
        width >= 840 -> WindowLayoutType.EXPANDED
        width >= 600 -> WindowLayoutType.MEDIUM
        else -> WindowLayoutType.COMPACT
    }
    val landscape = width > height
    return WindowLayoutInfo(
        type = type,
        isLandscape = landscape,
        // M3 window classes: medium (600dp+) and expanded windows navigate with a rail.
        showNavigationRail = type != WindowLayoutType.COMPACT
    )
}
