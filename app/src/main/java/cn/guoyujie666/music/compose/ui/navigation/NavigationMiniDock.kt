package cn.guoyujie666.music.compose.ui.navigation

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.zIndex
import androidx.navigation3.runtime.NavKey
import cn.guoyujie666.music.compose.ui.home.HomeMiniPlayer
import cn.guoyujie666.music.compose.ui.home.LocalMiniPlayerBottomPadding
import cn.guoyujie666.music.compose.ui.home.viewmodel.PlayerViewModel

internal class MiniDockMeasurements {
    var heightPx by mutableIntStateOf(0)

    fun heightDp(density: Density): Dp = with(density) { heightPx.toDp() }
    var homeWidthPx by mutableIntStateOf(0)
        private set
    // Navigation-bar height above safe drawing, in logical dp. The physical
    // system inset is obtained live even before Home has been measured again.
    var homeBottomOffset by mutableStateOf(0.dp)
        private set

    fun measureHome(widthPx: Int, bottomAboveSafe: Dp) {
        homeWidthPx = widthPx
        homeBottomOffset = bottomAboveSafe.coerceAtLeast(0.dp)
    }
}

internal fun NavKey?.hasMiniDock(): Boolean =
    this == HomeRoute || this is SonglistDetailRoute ||
        this is SettingsDetailRoute && !fromPlayer

/** Padding belongs to each scene, not the top route: animated outgoing settings
 * otherwise acquire or lose their mini-player spacer halfway through a gesture. */
@Composable
internal fun SettingsMiniDockPadding(route: SettingsDetailRoute, content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalMiniPlayerBottomPadding provides if (route.hasMiniDock()) LocalMiniPlayerBottomPadding.current else 0.dp,
        content = content,
    )
}

/**
 * Return the fraction of the trip from the home navigation bar down to the detail
 * page's safe bottom. The same dock is used for both destinations.
 */
internal fun miniDockDetailFraction(route: NavKey?, previous: NavKey?, backProgress: Float?): Float {
    val anchor = if (route is PlayDetailRoute && route.fromMiniPlayer) previous else route
    if (anchor == HomeRoute || !anchor.hasMiniDock()) return 0f
    return if (route.hasMiniDock() && previous == HomeRoute && backProgress != null)
        1f - backProgress.coerceIn(0f, 1f)
    else 1f
}

/** The viewport and Home rail are measured in pixels. Never round-trip the
 * viewport through BoxWithConstraints.maxWidth's potentially stale density
 * then convert it back in a new LocalDensity after an interface-scale edit. */
internal fun miniDockWidthFraction(viewportWidthPx: Int, homeWidthPx: Int, detailFraction: Float): Float {
    if (viewportWidthPx <= 0 || homeWidthPx <= 0) return 1f
    val home = homeWidthPx.coerceAtMost(viewportWidthPx).toFloat() / viewportWidthPx
    return home + (1f - home) * detailFraction.coerceIn(0f, 1f)
}

/** Horizontal band belonging to the revealed page (or to the departing
 * page when a settings dock is returning to an existing full player). */
internal fun miniDockBackBand(width: Float, progress: Float, fromRight: Boolean, revealed: Boolean): Pair<Float, Float> {
    val exposed = width * progress.coerceIn(0f, 1f)
    return when {
        revealed && fromRight -> width - exposed to width
        revealed -> 0f to exposed
        fromRight -> 0f to width - exposed
        else -> exposed to width
    }
}

internal fun Modifier.clipMiniDockBand(progress: Float, fromRight: Boolean, revealed: Boolean): Modifier =
    drawWithContent {
        val (left, right) = miniDockBackBand(size.width, progress, fromRight, revealed)
        clipRect(left = left, right = right) { this@drawWithContent.drawContent() }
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
    backFromRight: () -> Boolean,
    sharedBackground: Boolean,
    openingFromMini: Boolean,
    onOpen: () -> Unit,
) {
    val gesture = backProgress()
    val fromMini = route is PlayDetailRoute && route.fromMiniPlayer && previousRoute.hasMiniDock()
    val showDock = route.hasMiniDock()
    val miniPreview = fromMini && gesture != null
    val departingDock = showDock && !previousRoute.hasMiniDock() && gesture != null
    val opacity = remember { Animatable(if (showDock) 1f else 0f) }
    LaunchedEffect(showDock, fromMini) {
        // Keep the same composited dock on the departing source until the
        // ordinary player enter animation covers it, instead of hiding on push.
        if (showDock) opacity.snapTo(1f)
        else if (!fromMini) opacity.snapTo(0f)
        else opacity.animateTo(0f, if (openingFromMini && sharedBackground)
            tween(300, easing = LinearEasing) else tween(320, easing = FastOutSlowInEasing))
    }
    val fractionTarget = miniDockDetailFraction(route, previousRoute, gesture)
    val fraction = remember { Animatable(fractionTarget) }
    LaunchedEffect(route, previousRoute, gesture) {
        if (gesture != null || fromMini) fraction.snapTo(fractionTarget)
        else fraction.animateTo(fractionTarget, tween(300, easing = FastOutSlowInEasing))
    }
    // Keep the artwork anchor mounted at the mini-player position when entering
    // the full player, even though its controls must not receive any touches.
    if (hidden || (!showDock && !fromMini)) return
    val visible = showDock || miniPreview || openingFromMini && opacity.value > 0f
    val position = if (gesture != null || fromMini) fractionTarget else fraction.value
    val safeBottom = WindowInsets.safeDrawing.asPaddingValues().calculateBottomPadding()
    val homeBottom = safeBottom + measurements.homeBottomOffset
    val fromRight = backFromRight()
    val slidingOpen = !showDock && !miniPreview && openingFromMini && sharedBackground
    PlayerCoverScene(
        Modifier.fillMaxSize().zIndex(if (visible) 1f else -1f).then(
            when {
                gesture != null && (miniPreview || departingDock) ->
                    Modifier.clipMiniDockBand(gesture, fromRight, miniPreview)
                // The incoming transparent-background player slides over
                // the source; draw only in its still-uncovered strip.
                slidingOpen -> Modifier.clipMiniDockBand(opacity.value, false, true)
                else -> Modifier
            },
        ),
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val viewportWidthPx = constraints.maxWidth
            val widthFraction = miniDockWidthFraction(viewportWidthPx, measurements.homeWidthPx, position)
            val bottom = lerp(homeBottom, safeBottom, position)
            Box(
                Modifier.align(Alignment.BottomEnd)
                    .fillMaxWidth(widthFraction)
                    .padding(bottom = bottom)
                    .graphicsLayer {
                        alpha = when {
                            showDock || miniPreview || slidingOpen -> 1f
                            openingFromMini -> opacity.value
                            else -> 0f
                        }
                        // Only the target page's exposed strip is drawn during
                        // back. In shared-background mode its content slides too.
                        if (sharedBackground && miniPreview && gesture != null) {
                            translationX = (if (fromRight) -1f else 1f) *
                                (gesture - 1f) * viewportWidthPx
                        } else if (departingDock && gesture != null) {
                            translationX = (if (fromRight) -1f else 1f) * gesture * viewportWidthPx
                        } else if (slidingOpen) {
                            translationX = -(1f - opacity.value) * viewportWidthPx
                        }
                    }
                    .then(if (visible) Modifier else Modifier.clearAndSetSemantics {}),
                contentAlignment = Alignment.Center,
            ) {
                HomeMiniPlayer(
                    player = player,
                    allowSeek = allowSeek,
                    onOpenPlayer = onOpen,
                    interactive = showDock && gesture == null,
                    modifier = Modifier.onSizeChanged {
                        measurements.heightPx = it.height
                    }.windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Horizontal))
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                        .widthIn(max = 640.dp)
                        .testTag("navigationMiniDock"),
                )
            }
        }
    }
}
