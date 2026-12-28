package cn.guoyujie666.music.compose.ui.navigation

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.zIndex
import androidx.navigation3.runtime.NavKey
import cn.guoyujie666.music.compose.ui.home.HomeMiniPlayer
import cn.guoyujie666.music.compose.ui.home.viewmodel.PlayerViewModel

internal class MiniDockMeasurements {
    var height by mutableStateOf(0.dp)
    var homeWidthPx by mutableIntStateOf(0)
        private set
    var homeBottom by mutableStateOf<Dp?>(null)
        private set

    fun measureHome(widthPx: Int, bottom: Dp) {
        homeWidthPx = widthPx
        homeBottom = bottom
    }
}

internal fun NavKey?.hasMiniDock(): Boolean =
    this == HomeRoute || this is SonglistDetailRoute

/**
 * Return the fraction of the trip from the home navigation bar down to the detail
 * page's safe bottom. The same dock is used for both destinations.
 */
internal fun miniDockDetailFraction(route: NavKey?, previous: NavKey?, backProgress: Float?): Float {
    val anchor = if (route is PlayDetailRoute && route.fromMiniPlayer) previous else route
    if (anchor !is SonglistDetailRoute) return 0f
    return if (route is SonglistDetailRoute && previous == HomeRoute && backProgress != null)
        1f - backProgress.coerceIn(0f, 1f)
    else 1f
}

@Composable
internal fun NavigationMiniDock(
    route: NavKey?,
    previousRoute: NavKey?,
    measurements: MiniDockMeasurements,
    player: PlayerViewModel,
    hidden: Boolean,
    allowSeek: Boolean,
    backProgress: () -> Float?,
    onOpen: () -> Unit,
) {
    val gesture = backProgress()
    val fromMini = route is PlayDetailRoute && route.fromMiniPlayer && previousRoute.hasMiniDock()
    val showDock = route.hasMiniDock()
    val miniPreview = fromMini && gesture != null
    val fractionTarget = miniDockDetailFraction(route, previousRoute, gesture)
    val fraction = remember { Animatable(fractionTarget) }
    LaunchedEffect(route, previousRoute, gesture) {
        if (gesture != null || fromMini) fraction.snapTo(fractionTarget)
        else fraction.animateTo(fractionTarget, tween(300, easing = FastOutSlowInEasing))
    }
    // Keep the artwork anchor mounted at the mini-player position when entering
    // the full player, even though its controls must not receive any touches.
    if (hidden || (!showDock && !fromMini)) return
    val visible = showDock || miniPreview
    val density = LocalDensity.current
    val position = if (gesture != null || fromMini) fractionTarget else fraction.value
    val safeBottom = WindowInsets.safeDrawing.asPaddingValues().calculateBottomPadding()
    val homeBottom = measurements.homeBottom?.coerceAtLeast(safeBottom) ?: safeBottom
    val homeWidth = with(density) { measurements.homeWidthPx.toDp() }
    PlayerCoverScene(Modifier.fillMaxSize().zIndex(if (visible) 1f else -1f)) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val width = lerp(homeWidth.takeIf { it > 0.dp }?.coerceAtMost(maxWidth) ?: maxWidth, maxWidth, position)
            val bottom = lerp(homeBottom, safeBottom, position)
            Box(
                Modifier.align(Alignment.BottomEnd)
                    .width(width)
                    .padding(bottom = bottom)
                    .graphicsLayer { alpha = if (showDock) 1f else (gesture ?: 0f).coerceIn(0f, 1f) }
                    .then(if (visible) Modifier else Modifier.clearAndSetSemantics {}),
                contentAlignment = Alignment.Center,
            ) {
                HomeMiniPlayer(
                    player = player,
                    allowSeek = allowSeek,
                    onOpenPlayer = onOpen,
                    interactive = showDock && gesture == null,
                    modifier = Modifier.onSizeChanged {
                        measurements.height = with(density) { it.height.toDp() }
                    }.windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Horizontal))
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                        .widthIn(max = 640.dp),
                )
            }
        }
    }
}
