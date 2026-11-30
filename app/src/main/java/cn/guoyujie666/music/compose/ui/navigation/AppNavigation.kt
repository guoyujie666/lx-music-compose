package cn.guoyujie666.music.compose.ui.navigation

import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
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
import androidx.navigation3.ui.defaultPredictivePopTransitionSpec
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
import cn.guoyujie666.music.compose.ui.songlistdetail.SonglistDetailScreen

private const val SETTINGS_DETAIL = "settings.detail"
private const val PLAYER_TRANSITION_ROLE = "playback.cover.role"
private const val PLAYER_FROM_MINI = "playback.cover.fromMini"

private fun Scene<NavKey>.playerTransitionRole(): PlayerTransitionRoute =
    entries.lastOrNull()?.metadata?.get(PLAYER_TRANSITION_ROLE) as? PlayerTransitionRoute
        ?: PlayerTransitionRoute.OTHER

private fun Scene<NavKey>.playerFromMini(): Boolean =
    entries.lastOrNull()?.metadata?.get(PLAYER_FROM_MINI) == true

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun AppNavigation(backGestures: BackGestureSettings) = SharedTransitionLayout(modifier = Modifier.fillMaxSize()) {
    val predictiveBackHandler: PredictiveBackAnimationHandler = remember { MiuixPredictiveBackAnimation() }

    val backStack = rememberNavBackStack(HomeRoute)
    val navigator = remember(backStack) { Navigator(backStack) }

    // Keep the outgoing player's selection available until the pop transition finishes.
    val coverSettled = rememberSaveable { mutableStateOf(true) }
    val sharedScope = this

    CompositionLocalProvider(
        LocalNavigator provides navigator,
        LocalPlayerSharedTransition provides sharedScope,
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
                entry<HomeRoute>(metadata = mapOf(PLAYER_TRANSITION_ROLE to PlayerTransitionRoute.HOME)) {
                    HomeScreen(navigator = navigator, onOpenPlayer = {
                        coverSettled.value = true
                        navigator.push(PlayDetailRoute(fromMiniPlayer = true))
                    })
                }

                entry<PlayDetailRoute>(metadata = { key ->
                    mapOf(
                        PLAYER_TRANSITION_ROLE to PlayerTransitionRoute.PLAYER,
                        PLAYER_FROM_MINI to key.fromMiniPlayer
                    )
                }) { key ->
                    PlayDetailScreen(
                        onBack = { navigator.goBack() },
                        onShowComment = { navigator.push(CommentRoute) },
                        onShowDesktopLyrics = { navigator.push(SettingsDetailRoute("desktopLyric")) },
                        shareCover = key.fromMiniPlayer,
                        onCoverSettledChange = { coverSettled.value = it }
                    )
                }

                entry<SonglistDetailRoute> { key ->
                    SonglistDetailScreen(listId = key.listId, source = key.source, onBack = { navigator.goBack() })
                }

                entry<CommentRoute> {
                    CommentScreen(musicInfo = null, onBack = { navigator.goBack() })
                }

                entry<SettingsDetailRoute>(metadata = mapOf(SETTINGS_DETAIL to true)) { key ->
                    SettingsCategoryDetail(category = key.category, onBack = { navigator.goBack() })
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
            predictiveBackEnabled = backGestures.predictiveBackEnabled,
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
                    blockInputDuringTransition = true
                ),
                predictivePopTransitionSpec = { swipeEdge ->
                    if (swipeEdge == NavigationEvent.EDGE_NONE) {
                        // The app's horizontal drag seeks the linear, full-width page slide.
                        defaultPredictivePopTransitionSpec<NavKey>().invoke(this, swipeEdge)
                    } else if (usesPlayerCoverTransition(
                            initialState.playerTransitionRole(), targetState.playerTransitionRole(),
                            initialState.playerFromMini(), coverSettled.value
                        )
                    ) playerCoverSceneTransform(opening = false)
                    else with(predictiveBackHandler) { onPredictivePopTransitionSpec(swipeEdge) }
                },
                popTransitionSpec = {
                    if (usesPlayerCoverTransition(
                            initialState.playerTransitionRole(), targetState.playerTransitionRole(),
                            initialState.playerFromMini(), coverSettled.value
                        )
                    ) playerCoverSceneTransform(opening = false)
                    else if (initialState.entries.lastOrNull()?.metadata?.get(SETTINGS_DETAIL) == true)
                        defaultPopTransitionSpec<NavKey>().invoke(this)
                    else with(predictiveBackHandler) { onPopTransitionSpec() }
                },
                transitionSpec = {
                    if (usesPlayerCoverTransition(
                            initialState.playerTransitionRole(), targetState.playerTransitionRole(),
                            targetState.playerFromMini(), coverSettled.value
                        )
                    ) playerCoverSceneTransform(opening = true)
                    else if (targetState.entries.lastOrNull()?.metadata?.get(SETTINGS_DETAIL) == true)
                        defaultTransitionSpec<NavKey>().invoke(this)
                    else with(predictiveBackHandler) { onTransitionSpec() }
                }
            )
        }
    }
}
