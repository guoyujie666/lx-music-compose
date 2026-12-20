package cn.guoyujie666.music.compose.ui.navigation

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDp
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.navigation3.ui.LocalNavAnimatedContentScope

internal enum class PlayerTransitionRoute { OTHER, HOME, PLAYER }

internal fun usesPlayerCoverTransition(
    from: PlayerTransitionRoute, to: PlayerTransitionRoute, fromMiniPlayer: Boolean, coverSettled: Boolean
): Boolean = fromMiniPlayer && when {
    from == PlayerTransitionRoute.HOME && to == PlayerTransitionRoute.PLAYER -> true
    from == PlayerTransitionRoute.PLAYER && to == PlayerTransitionRoute.HOME -> coverSettled
    else -> false
}

@OptIn(ExperimentalSharedTransitionApi::class)
internal val LocalPlayerSharedTransition = staticCompositionLocalOf<SharedTransitionScope?> { null }

internal val LocalPlayerCoverFlip = staticCompositionLocalOf { false }

internal fun playerCoverFlipTarget(expanded: Boolean, visible: Boolean): Float =
    if (expanded == visible) 1f else 0f

// Switch faces edge-on so the same artwork stays readable on both sides.
internal fun playerCoverRotationY(progress: Float): Float =
    if (progress < 0.5f) progress * 180f else (progress - 1f) * 180f

private const val PLAYER_COVER_KEY = "playback-shared-cover"
internal const val PLAYER_COVER_TRANSITION_MS = 320

/** Home stays anchored underneath; only the player surface fades around the traveling cover. */
internal fun playerCoverSceneTransform(opening: Boolean): ContentTransform = if (opening) {
    fadeIn(tween(PLAYER_COVER_TRANSITION_MS, easing = FastOutSlowInEasing)) togetherWith ExitTransition.None
} else {
    EnterTransition.None togetherWith fadeOut(tween(PLAYER_COVER_TRANSITION_MS, easing = FastOutSlowInEasing))
}

/** Both sides describe the same shape at each end of the shared transition. */
internal fun playerCoverCornerRadius(expanded: Boolean, visible: Boolean, miniRadius: Dp = 6.dp): Dp =
    if (expanded == visible) 16.dp else miniRadius

internal fun playerCoverCornerAnimationSpec() =
    tween<Dp>(PLAYER_COVER_TRANSITION_MS, easing = FastOutSlowInEasing)

/** Share one clip with the image; its radius follows the seekable navigation transition. */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun Modifier.sharedPlayerCover(
    enabled: Boolean = true,
    expanded: Boolean = false,
    miniCornerRadius: Dp = 6.dp
): Modifier {
    val sharedScope = LocalPlayerSharedTransition.current
    // During an interactive back slide the artwork must stay inside its page's layer.
    if (!enabled || sharedScope == null || LocalSlidingBack.current) {
        return clip(RoundedCornerShape(playerCoverCornerRadius(expanded, visible = true, miniRadius = miniCornerRadius)))
    }
    val visibility = LocalNavAnimatedContentScope.current
    val cornerRadius = visibility.transition.animateDp(
        transitionSpec = { playerCoverCornerAnimationSpec() },
        label = "playerCoverCornerRadius"
    ) { state ->
        playerCoverCornerRadius(expanded, visible = state == EnterExitState.Visible, miniRadius = miniCornerRadius)
    }
    val flipProgress = if (LocalPlayerCoverFlip.current) {
        visibility.transition.animateFloat(
            transitionSpec = { tween(PLAYER_COVER_TRANSITION_MS, easing = FastOutSlowInEasing) },
            label = "playerCoverFlip"
        ) { state ->
            playerCoverFlipTarget(expanded, visible = state == EnterExitState.Visible)
        }
    } else null
    return with(sharedScope) {
        val coverState = rememberSharedContentState(PLAYER_COVER_KEY)
        this@sharedPlayerCover.sharedElement(
            sharedContentState = coverState,
            animatedVisibilityScope = visibility,
            boundsTransform = { _, _ -> tween(PLAYER_COVER_TRANSITION_MS, easing = FastOutSlowInEasing) },
            zIndexInOverlay = 1f
        ).graphicsLayer {
            // Read the animation during drawing, including a partially cancelled back gesture.
            if (flipProgress != null && coverState.isMatchFound) {
                rotationY = playerCoverRotationY(flipProgress.value)
                cameraDistance = (size.width * 4f).coerceAtLeast(1f)
            }
            shape = RoundedCornerShape(cornerRadius.value)
            clip = true
        }
    }
}
