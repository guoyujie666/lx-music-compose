package cn.guoyujie666.music.compose.ui.animation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.Modifier
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.scene.Scene
import androidx.navigation3.ui.defaultPredictivePopTransitionSpec
import androidx.navigationevent.NavigationEventTransitionState

class MiuixPredictiveBackAnimation : PredictiveBackAnimationHandler {
    override suspend fun onBackPressed(transitionState: NavigationEventTransitionState?, currentPageKey: NavKey?) {}

    @Composable
    override fun Modifier.predictiveBackAnimationDecorator(
        transitionState: NavigationEventTransitionState?,
        contentPageKey: Any,
        currentPageKey: NavKey?
    ): Modifier = this

    override fun AnimatedContentTransitionScope<Scene<NavKey>>.onPredictivePopTransitionSpec(
        swipeEdge: Int
    ): ContentTransform = defaultPredictivePopTransitionSpec<NavKey>().invoke(this, swipeEdge)

    override fun AnimatedContentTransitionScope<Scene<NavKey>>.onPopTransitionSpec(): ContentTransform {
        val expressiveOffset = spring<IntOffset>(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        )
        val expressiveFade = spring<Float>(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        )
        return (
            slideInHorizontally(animationSpec = expressiveOffset) { -it / 3 } + fadeIn(animationSpec = expressiveFade)
        ) togetherWith (
            slideOutHorizontally(animationSpec = expressiveOffset) { it / 3 } + fadeOut(animationSpec = expressiveFade)
        )
    }

    override fun AnimatedContentTransitionScope<Scene<NavKey>>.onTransitionSpec(): ContentTransform {
        val expressiveOffset = spring<IntOffset>(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        )
        val expressiveFade = spring<Float>(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        )
        return (
            slideInHorizontally(animationSpec = expressiveOffset) { it } + fadeIn(animationSpec = expressiveFade)
        ) togetherWith (
            slideOutHorizontally(animationSpec = expressiveOffset) { -it / 3 } + fadeOut(animationSpec = expressiveFade)
        )
    }
}
