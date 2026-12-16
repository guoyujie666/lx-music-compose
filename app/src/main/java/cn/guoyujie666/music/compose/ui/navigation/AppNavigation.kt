package cn.guoyujie666.music.compose.ui.navigation

import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.scene.Scene
import androidx.navigation3.scene.SceneInfo
import androidx.navigation3.scene.SinglePaneSceneStrategy
import androidx.navigation3.scene.rememberSceneState
import androidx.navigation3.ui.NavDisplay
import androidx.navigation3.ui.NavDisplayTransitionEffects
import androidx.navigation3.ui.defaultPopTransitionSpec
import androidx.navigation3.ui.defaultTransitionSpec
import androidx.navigationevent.NavigationEvent
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import cn.guoyujie666.music.compose.core.model.BackGestureSettings
import cn.guoyujie666.music.compose.ui.animation.MiuixPredictiveBackAnimation
import cn.guoyujie666.music.compose.ui.animation.PredictiveBackAnimationHandler
import cn.guoyujie666.music.compose.ui.comment.CommentScreen
import cn.guoyujie666.music.compose.ui.home.HomeScreen
import cn.guoyujie666.music.compose.ui.home.tabs.SettingsCategoryDetail
import cn.guoyujie666.music.compose.ui.playdetail.PlayDetailScreen
import cn.guoyujie666.music.compose.ui.playdetail.components.ArtworkPage
import cn.guoyujie666.music.compose.ui.songlistdetail.SonglistDetailScreen
import cn.guoyujie666.music.compose.ui.theme.LocalThemeColors

private const val MIUIX_PAGE_SLIDE = "navigation.miuix.slide"
private const val PLAYER_TRANSITION_ROLE = "playback.cover.role"
private const val PLAYER_FROM_MINI = "playback.cover.fromMini"

private fun Scene<NavKey>.playerTransitionRole(): PlayerTransitionRoute =
    entries.lastOrNull()?.metadata?.get(PLAYER_TRANSITION_ROLE) as? PlayerTransitionRoute
        ?: PlayerTransitionRoute.OTHER

private fun Scene<NavKey>.playerFromMini(): Boolean =
    entries.lastOrNull()?.metadata?.get(PLAYER_FROM_MINI) == true

// With transparent entries the two foregrounds must meet at the moving edge, not overlap.
internal fun slidePages(direction: Int, shared: Boolean) =
    (if (shared) slideInHorizontally(tween(300, easing = LinearEasing)) { -direction * it }
     else EnterTransition.None) togetherWith
        slideOutHorizontally(tween(300, easing = LinearEasing)) { direction * it }

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun AppNavigation(backGestures: BackGestureSettings) = SharedTransitionLayout(modifier = Modifier.fillMaxSize()) {
    val predictiveBackHandler: PredictiveBackAnimationHandler = remember { MiuixPredictiveBackAnimation() }

    val backStack = rememberNavBackStack(HomeRoute)
    val navigator = remember(backStack) { Navigator(backStack) }
    val sharedBackground = LocalThemeColors.current.usesSharedBackground

    // Keep the outgoing player's selection available until the pop transition finishes.
    val flipCover = rememberSaveable { mutableStateOf(false) }
    val coverSettled = rememberSaveable { mutableStateOf(true) }
    val sharedScope = this

    CompositionLocalProvider(
        LocalNavigator provides navigator,
        LocalPlayerSharedTransition provides sharedScope,
        LocalPlayerCoverFlip provides flipCover.value,
        LocalBackGestures provides backGestures,
    ) {
        val onBack: () -> Unit = navigator::pop

        val entries = rememberDecoratedNavEntries(
            backStack = backStack,
            entryDecorators = listOf(
                rememberSaveableStateHolderNavEntryDecorator(),
                rememberViewModelStoreNavEntryDecorator(),
            ),
            entryProvider = entryProvider {
                // Keep the keys used by Navigation3 1.1 when restoring saved page state.
                entry<HomeRoute>(clazzContentKey = { it.toString() }, metadata = mapOf(PLAYER_TRANSITION_ROLE to PlayerTransitionRoute.HOME)) {
                    ArtworkPage {
                        HomeScreen(navigator = navigator, onOpenPlayer = { useFlip ->
                            // Keep the same choice through recomposition, back previews and pop.
                            flipCover.value = useFlip
                            coverSettled.value = true
                            navigator.push(PlayDetailRoute(fromMiniPlayer = true))
                        })
                    }
                }

                entry<PlayDetailRoute>(clazzContentKey = { it.toString() }, metadata = { key ->
                    mapOf(
                        PLAYER_TRANSITION_ROLE to PlayerTransitionRoute.PLAYER,
                        PLAYER_FROM_MINI to key.fromMiniPlayer
                    )
                }) { key ->
                    PlayDetailScreen(
                        onBack = onBack,
                        onShowComment = { navigator.push(CommentRoute) },
                        onShowDesktopLyrics = { navigator.push(SettingsDetailRoute("desktopLyric")) },
                        shareCover = key.fromMiniPlayer,
                        onCoverSettledChange = { coverSettled.value = it }
                    )
                }

                entry<SonglistDetailRoute>(clazzContentKey = { it.toString() }, metadata = mapOf(MIUIX_PAGE_SLIDE to true)) { key ->
                    ArtworkPage { SonglistDetailScreen(listId = key.listId, source = key.source, onBack = onBack) }
                }

                entry<CommentRoute>(clazzContentKey = { it.toString() }, metadata = mapOf(MIUIX_PAGE_SLIDE to true)) {
                    ArtworkPage { CommentScreen(onBack = onBack) }
                }

                entry<SettingsDetailRoute>(clazzContentKey = { it.toString() }, metadata = mapOf(MIUIX_PAGE_SLIDE to true)) { key ->
                    ArtworkPage { SettingsCategoryDetail(category = key.category, onBack = onBack) }
                }
            }
        )

        val sceneState = rememberSceneState(
            entries = entries,
            sceneStrategies = listOf(SinglePaneSceneStrategy()),
            sceneDecoratorStrategies = emptyList(),
            sharedTransitionScope = sharedScope,
            onBack = onBack
        )
        val canGoBack = sceneState.currentScene.previousEntries.isNotEmpty()
        val displayState = rememberBackGestureState(
            currentInfo = SceneInfo(sceneState.currentScene),
            backInfo = sceneState.previousScenes.map { SceneInfo(it) },
            canGoBack = canGoBack,
            predictiveBackEnabled = backGestures.predictiveBackEnabled || backGestures.horizontalBackEnabled,
            onBack = onBack,
        )
        val dispatcher = checkNotNull(LocalNavigationEventDispatcherOwner.current).navigationEventDispatcher
        Box(
            Modifier.fillMaxSize().horizontalBackGesture(
                dispatcher,
                enabled = backGestures.horizontalBackEnabled && canGoBack,
                route = navigator.current(),
            ),
        ) {
            NavDisplay(
                sceneState = sceneState,
                navigationEventState = displayState,
                modifier = Modifier.fillMaxSize(),
                transitionEffects = NavDisplayTransitionEffects(
                    dimAmount = 0f,
                    blockInputDuringTransition = true
                ),
                predictivePopTransitionSpec = { swipeEdge ->
                    if (!backGestures.predictiveBackEnabled && swipeEdge != NavigationEvent.EDGE_NONE) {
                        // Horizontal app swipes may still be enabled independently of system previews.
                        fadeIn(snap(delayMillis = 300)) togetherWith ExitTransition.None
                    } else {
                        slidePages(if (swipeEdge == NavigationEvent.EDGE_RIGHT) -1 else 1, sharedBackground)
                    }
                },
                popTransitionSpec = {
                    val from = initialState.playerTransitionRole()
                    val to = targetState.playerTransitionRole()
                    val leavingSlidePage = initialState.entries.lastOrNull()?.metadata?.get(MIUIX_PAGE_SLIDE) == true
                    when {
                        sharedBackground -> EnterTransition.None togetherWith ExitTransition.None
                        usesPlayerCoverTransition(from, to, initialState.playerFromMini(), coverSettled.value) ->
                            playerCoverSceneTransform(opening = false)
                        to == PlayerTransitionRoute.HOME -> EnterTransition.None togetherWith ExitTransition.None
                        leavingSlidePage -> defaultPopTransitionSpec<NavKey>().invoke(this)
                        else -> with(predictiveBackHandler) { onPopTransitionSpec() }
                    }
                },
                transitionSpec = {
                    if (sharedBackground) slidePages(direction = -1, shared = true)
                    else if (usesPlayerCoverTransition(
                            initialState.playerTransitionRole(), targetState.playerTransitionRole(),
                            targetState.playerFromMini(), coverSettled.value
                        )
                    ) playerCoverSceneTransform(opening = true)
                    else if (targetState.entries.lastOrNull()?.metadata?.get(MIUIX_PAGE_SLIDE) == true)
                        defaultTransitionSpec<NavKey>().invoke(this)
                    else with(predictiveBackHandler) { onTransitionSpec() }
                }
            )
        }
    }
}
