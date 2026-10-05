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
    val width = configuration.screenWidthDp
    val height = configuration.screenHeightDp
    val type = when {
        width >= 840 -> WindowLayoutType.EXPANDED
        width >= 600 -> WindowLayoutType.MEDIUM
        else -> WindowLayoutType.COMPACT
    }
    val landscape = width > height
    return WindowLayoutInfo(
        type = type,
        isLandscape = landscape,
        showNavigationRail = type == WindowLayoutType.EXPANDED ||
            (type == WindowLayoutType.MEDIUM && landscape)
    )
}
