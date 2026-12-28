package cn.guoyujie666.music.compose.ui.navigation

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.toSize
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import cn.guoyujie666.music.compose.ui.common.LocalPlayerCover
import cn.guoyujie666.music.compose.ui.common.MaxPlayerCoverSize
import cn.guoyujie666.music.compose.ui.common.PlayerCoverContent

internal enum class PlayerTransitionRoute { OTHER, HOME, MINI_DETAIL, PLAYER }

internal fun usesPlayerCoverTransition(
    from: PlayerTransitionRoute, to: PlayerTransitionRoute, fromMiniPlayer: Boolean, coverSettled: Boolean
): Boolean = fromMiniPlayer && when {
    (from == PlayerTransitionRoute.HOME || from == PlayerTransitionRoute.MINI_DETAIL) && to == PlayerTransitionRoute.PLAYER -> true
    from == PlayerTransitionRoute.PLAYER && (to == PlayerTransitionRoute.HOME || to == PlayerTransitionRoute.MINI_DETAIL) -> coverSettled
    else -> false
}

internal fun isMiniCoverReturn(from: NavKey?, to: NavKey?, coverSettled: Boolean): Boolean =
    from is PlayDetailRoute && from.fromMiniPlayer && to.hasMiniDock() && coverSettled

internal fun shouldReturnToExistingPlayer(from: NavKey?, to: NavKey?): Boolean =
    from is SettingsDetailRoute && to is PlayDetailRoute

internal fun playerCoverFlipTarget(expanded: Boolean, visible: Boolean): Float =
    if (expanded == visible) 1f else 0f

// Switch faces edge-on so the same artwork stays readable on both sides.
internal fun playerCoverRotationY(progress: Float): Float =
    if (progress < 0.5f) progress * 180f else (progress - 1f) * 180f

internal const val PLAYER_COVER_TRANSITION_MS = 320

internal fun <T> playerCoverAnimationSpec() = tween<T>(PLAYER_COVER_TRANSITION_MS, easing = FastOutSlowInEasing)

/** Home stays anchored underneath; only the player surface fades around the traveling cover. */
internal fun playerCoverSceneTransform(opening: Boolean): ContentTransform = if (opening) {
    fadeIn(playerCoverAnimationSpec()) togetherWith ExitTransition.None
} else {
    EnterTransition.None togetherWith fadeOut(playerCoverAnimationSpec())
}

/** Both sides describe the same shape at each end of the shared transition. */
internal fun playerCoverCornerRadius(expanded: Boolean, visible: Boolean, miniRadius: Dp = 6.dp): Dp =
    if (expanded == visible) 16.dp else miniRadius

private class CoverAnchor(val sceneKey: Any?, val fraction: State<Float>?, val running: () -> Boolean = { false }) {
    var bounds by mutableStateOf(Rect.Zero)
}

private class CoverPair(
    val enabled: State<Boolean>,
    val sceneAnimation: State<Boolean>,
    val backProgress: State<(Any?) -> Float?>,
) {
    var mini by mutableStateOf<CoverAnchor?>(null)
    var player by mutableStateOf<CoverAnchor?>(null)

    // Once the cover settles, let its own page draw it. Other routes can slide
    // the full cover with their page but must never reanimate the old mini anchor.
    val paired get() = enabled.value &&
        mini?.bounds?.isEmpty == false && player?.bounds?.isEmpty == false &&
        (backProgress.value(player?.sceneKey) != null || (sceneAnimation.value && player?.running?.invoke() == true))
}

private val LocalCoverPair = staticCompositionLocalOf<CoverPair?> { null }
private class SceneOrigin(val key: Any?) { var coordinates: LayoutCoordinates? = null }
private val LocalSceneOrigin = staticCompositionLocalOf<SceneOrigin?> { null }

// Measure relative to each page, so neither page's horizontal slide affects the cover path.
@Composable
internal fun PlayerCoverScene(modifier: Modifier, sceneKey: Any? = null, content: @Composable () -> Unit) {
    val origin = remember(sceneKey) { SceneOrigin(sceneKey) }
    CompositionLocalProvider(LocalSceneOrigin provides origin) {
        Box(modifier.onPlaced { origin.coordinates = it }) { content() }
    }
}

/** Keep the overlay at a fixed resolution. Only its layer changes as the user drags. */
@Composable
internal fun PlayerCoverHost(
    flip: Boolean,
    backProgress: (Any?) -> Float?,
    modifier: Modifier = Modifier,
    transitionEnabled: Boolean = true,
    sceneAnimationEnabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val enabled = rememberUpdatedState(transitionEnabled)
    val progress = rememberUpdatedState(backProgress)
    val sceneAnimation = rememberUpdatedState(sceneAnimationEnabled)
    val pair = remember { CoverPair(enabled, sceneAnimation, progress) }
    val miniRadius = miniCoverRadius()
    Box(modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalCoverPair provides pair, content = content)
        PlayerCoverContent(
            modifier = Modifier.align(AbsoluteAlignment.TopLeft)
                .widthIn(max = MaxPlayerCoverSize).aspectRatio(1f).graphicsLayer {
                    val mini = pair.mini
                    val player = pair.player
                    if (mini == null || player == null || !pair.paired || size.isEmpty()) {
                        alpha = 0f
                        return@graphicsLayer
                    }
                    alpha = 1f
                    // Prefer the live gesture, including its settle/rollback frames. A normal
                    // push or button pop follows the player's NavDisplay animation instead.
                    val fraction = backProgress(player.sceneKey)?.let { 1f - it } ?: player.fraction?.value ?: 1f
                    val bounds = lerp(mini.bounds, player.bounds, fraction)
                    translationX = bounds.center.x - size.width / 2
                    translationY = bounds.center.y - size.height / 2
                    scaleX = bounds.width / size.width
                    scaleY = scaleX
                    if (flip) {
                        rotationY = playerCoverRotationY(fraction)
                        cameraDistance = size.width * 4f
                    }
                    shape = RoundedCornerShape(lerp(miniRadius, 16.dp, fraction) / scaleX)
                    clip = true
                },
            expanded = true,
            contentDescription = null,
        )
    }
}

@Composable
private fun miniCoverRadius() = if (LocalPlayerCover.current == null) 8.dp else 6.dp

@Composable
internal fun Modifier.sharedPlayerCover(
    enabled: Boolean = true,
    expanded: Boolean = false,
): Modifier {
    val pair = LocalCoverPair.current
    val origin = LocalSceneOrigin.current
    val clipped = clip(RoundedCornerShape(playerCoverCornerRadius(expanded, visible = true, miniRadius = miniCoverRadius())))
    if (!enabled || pair == null || origin == null) return clipped
    val transition = if (expanded) LocalNavAnimatedContentScope.current.transition else null
    val fraction = if (transition != null) {
        transition.animateFloat(
            transitionSpec = { playerCoverAnimationSpec() },
            label = "playerCoverExpansion"
        ) { state ->
            playerCoverFlipTarget(expanded, visible = state == EnterExitState.Visible)
        }
    } else null
    val anchor = remember(origin, fraction, transition) {
        CoverAnchor(origin.key, fraction) {
            transition != null && (transition.isRunning || transition.currentState != transition.targetState)
        }
    }
    DisposableEffect(pair, anchor) {
        if (expanded) pair.player = anchor else pair.mini = anchor
        onDispose {
            if (pair.player === anchor) pair.player = null
            if (pair.mini === anchor) pair.mini = null
        }
    }
    return clipped.onPlaced { coordinates ->
        val page = origin.coordinates ?: return@onPlaced
        anchor.bounds = Rect(page.localPositionOf(coordinates), coordinates.size.toSize())
    }.drawWithContent {
        if ((pair.player !== anchor && pair.mini !== anchor) || !pair.paired) drawContent()
    }
}
