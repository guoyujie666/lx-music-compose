package cn.guoyujie666.music.compose.ui.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalDensity
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.guoyujie666.music.compose.ui.home.LocalMiniPlayerBottomPadding
import cn.guoyujie666.music.compose.ui.home.viewmodel.PlayerViewModel
import cn.guoyujie666.music.compose.ui.home.viewmodel.SettingsViewModel
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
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

internal const val MIUIX_PAGE_SLIDE = "navigation.miuix.slide"
internal const val PLAYER_TRANSITION_ROLE = "playback.cover.role"
internal const val PLAYER_FROM_MINI = "playback.cover.fromMini"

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

internal enum class NavigationPopMotion { NONE, SHARED_SLIDE, PLAYER_COVER, PAGE_SLIDE, EXPRESSIVE }

/**
 * A direct pop has not moved the pages yet. Only a completed interactive
 * return should keep the old, already-settled gesture transition.
 */
internal fun navigationPopMotion(
    sharedBackground: Boolean,
    gestureCommitted: Boolean,
    from: PlayerTransitionRoute,
    to: PlayerTransitionRoute,
    playerFromMini: Boolean,
    coverSettled: Boolean,
    leavingSlidePage: Boolean,
): NavigationPopMotion = when {
    sharedBackground -> if (gestureCommitted) NavigationPopMotion.NONE else NavigationPopMotion.SHARED_SLIDE
    usesPlayerCoverTransition(from, to, playerFromMini, coverSettled) -> NavigationPopMotion.PLAYER_COVER
    gestureCommitted && to == PlayerTransitionRoute.HOME -> NavigationPopMotion.NONE
    leavingSlidePage -> NavigationPopMotion.PAGE_SLIDE
    else -> NavigationPopMotion.EXPRESSIVE
}

internal fun AnimatedContentTransitionScope<Scene<NavKey>>.appPopTransitionSpec(
    sharedBackground: Boolean,
    gestureCommitted: Boolean,
    coverSettled: Boolean,
    predictiveBackHandler: PredictiveBackAnimationHandler,
): ContentTransform = when (navigationPopMotion(
    sharedBackground = sharedBackground,
    gestureCommitted = gestureCommitted,
    from = initialState.playerTransitionRole(),
    to = targetState.playerTransitionRole(),
    playerFromMini = initialState.playerFromMini(),
    coverSettled = coverSettled,
    leavingSlidePage = initialState.entries.lastOrNull()?.metadata?.get(MIUIX_PAGE_SLIDE) == true,
)) {
    NavigationPopMotion.NONE -> EnterTransition.None togetherWith ExitTransition.None
    NavigationPopMotion.SHARED_SLIDE -> slidePages(direction = 1, shared = true)
    NavigationPopMotion.PLAYER_COVER -> playerCoverSceneTransform(opening = false)
    NavigationPopMotion.PAGE_SLIDE -> defaultPopTransitionSpec<NavKey>().invoke(this)
    NavigationPopMotion.EXPRESSIVE -> with(predictiveBackHandler) { onPopTransitionSpec() }
}

// An outgoing page can still be mounted for its animation. Never let a
// second click on its old back button pop an unrelated entry underneath.
internal fun Navigator.acceptsEntryBack(expected: NavKey, gestureInProgress: Boolean): Boolean =
    canGoBack() && current() == expected && !gestureInProgress

@Composable
fun AppNavigation(backGestures: BackGestureSettings) {
    val predictiveBackHandler: PredictiveBackAnimationHandler = remember { MiuixPredictiveBackAnimation() }

    val backStack = rememberNavBackStack(HomeRoute)
    val navigator = remember(backStack) { Navigator(backStack) }
    val sharedBackground = LocalThemeColors.current.usesSharedBackground
    val dock = remember { MiniDockMeasurements() }
    val player: PlayerViewModel = hiltViewModel()
    val preferences: SettingsViewModel = hiltViewModel()
    val settings by preferences.settings.collectAsStateWithLifecycle()
    val hideDock = settings.autoHidePlayBar && WindowInsets.ime.getBottom(LocalDensity.current) > 0

    // Keep the outgoing player's selection available until the pop transition finishes.
    val flipCover = rememberSaveable { mutableStateOf(false) }
    val coverSettled = rememberSaveable { mutableStateOf(true) }
    val queueDismiss = remember { mutableStateOf<(() -> Unit)?>(null) }
    // A fromMini route survives child screens; it is not proof that the
    // current navigation animation is a mini↔player artwork transition.
    val coverTransitionRequested = remember { mutableStateOf(false) }
    val openingFromMini = remember { mutableStateOf(false) }
    val motion = remember { BackGestureDecorator<NavKey>() }

    CompositionLocalProvider(
        LocalNavigator provides navigator,
        LocalBackGestures provides backGestures,
    ) {
        val onBack: () -> Unit = back@{
            if (navigator.current() is PlayDetailRoute) {
                queueDismiss.value?.let { it(); return@back }
            }
            coverTransitionRequested.value = isMiniCoverReturn(
                navigator.current(), backStack.getOrNull(backStack.lastIndex - 1), coverSettled.value,
            )
            openingFromMini.value = false
            navigator.pop()
        }

        fun onEntryBack(expected: NavKey) {
            if (navigator.acceptsEntryBack(expected, motion.activeBackProgress() != null)) onBack()
        }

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
                        HomeScreen(navigator = navigator, onDockMeasured = dock::measureHome)
                    }
                }

                entry<PlayDetailRoute>(clazzContentKey = { it.toString() }, metadata = { key ->
                    mapOf(
                        PLAYER_TRANSITION_ROLE to PlayerTransitionRoute.PLAYER,
                        PLAYER_FROM_MINI to key.fromMiniPlayer
                    )
                }) { key ->
                    PlayDetailScreen(
                        onBack = { onEntryBack(key) },
                        onShowComment = {
                            coverTransitionRequested.value = false
                            openingFromMini.value = false
                            navigator.push(CommentRoute)
                        },
                        onShowDesktopLyrics = {
                            coverTransitionRequested.value = false
                            openingFromMini.value = false
                            navigator.push(SettingsDetailRoute("desktopLyric", fromPlayer = true))
                        },
                        shareCover = key.fromMiniPlayer,
                        onCoverSettledChange = { coverSettled.value = it },
                        onQueueBackActionChange = { queueDismiss.value = it }
                    )
                }

                entry<SonglistDetailRoute>(clazzContentKey = { it.toString() }, metadata = mapOf(MIUIX_PAGE_SLIDE to true, PLAYER_TRANSITION_ROLE to PlayerTransitionRoute.MINI_DETAIL)) { key ->
                    ArtworkPage { SonglistDetailScreen(listId = key.listId, source = key.source, onBack = { onEntryBack(key) }) }
                }

                entry<CommentRoute>(clazzContentKey = { it.toString() }, metadata = mapOf(MIUIX_PAGE_SLIDE to true)) { key ->
                    ArtworkPage {
                        CompositionLocalProvider(LocalMiniPlayerBottomPadding provides 0.dp) {
                            CommentScreen(onBack = { onEntryBack(key) })
                        }
                    }
                }

                entry<SettingsDetailRoute>(clazzContentKey = { it.toString() }, metadata = { key ->
                    mapOf(
                        MIUIX_PAGE_SLIDE to true,
                        PLAYER_TRANSITION_ROLE to if (key.hasMiniDock()) PlayerTransitionRoute.MINI_DETAIL else PlayerTransitionRoute.OTHER,
                    )
                }) { key ->
                    ArtworkPage {
                        SettingsMiniDockPadding(key) {
                            SettingsCategoryDetail(category = key.category, onBack = { onEntryBack(key) })
                        }
                    }
                }
            }
        )

        val sceneState = rememberSceneState(
            entries = entries,
            sceneStrategies = listOf(SinglePaneSceneStrategy()),
            sceneDecoratorStrategies = listOf(motion),
            onBack = onBack
        )
        val canGoBack = sceneState.currentScene.previousEntries.isNotEmpty()
        val displayState = rememberBackGestureState(
            currentInfo = SceneInfo(sceneState.currentScene),
            backInfo = sceneState.previousScenes.map { SceneInfo(it) },
            canGoBack = canGoBack,
            predictiveBackEnabled = backGestures.predictiveBackEnabled,
            allowScenePreview = navigator.current() !is PlayDetailRoute || queueDismiss.value == null,
            // A swipe takes ownership from the previous push/pop. On cancellation
            // the full page must draw its own cover, even while the pager or
            // NavDisplay is still settling. A committed pop re-arms onBack.
            onGestureStarted = {
                coverTransitionRequested.value = false
                // A normal detail entry already has a native horizontal
                // transition to rewind; the shared PlayerCover path keeps
                // its dedicated preview/overlay ownership.
                motion.beginGesture(allowNativeEntry = navigator.current() !is PlayDetailRoute)
            },
            onGestureCommitted = motion::holdExit,
            onBack = onBack,
        )
        SideEffect {
            motion.display = displayState
            motion.shared = sharedBackground
        }
        val dispatcher = checkNotNull(LocalNavigationEventDispatcherOwner.current).navigationEventDispatcher
        val currentRoute = navigator.current()
        val previousRoute = backStack.getOrNull(backStack.lastIndex - 1)
        val gestureCoverReturn = motion.activeBackProgress() != null &&
            isMiniCoverReturn(currentRoute, previousRoute, coverSettled.value)
        PlayerCoverHost(
            flip = flipCover.value,
            backProgress = motion::backProgress,
            transitionEnabled = coverSettled.value && (coverTransitionRequested.value || gestureCoverReturn),
            // A gesture may drive its own scene but must not authorize an
            // unfinished NavDisplay fraction from a different transition.
            sceneAnimationEnabled = coverTransitionRequested.value,
            modifier = Modifier.fillMaxSize().horizontalBackGesture(
                dispatcher,
                enabled = backGestures.horizontalBackEnabled && canGoBack &&
                    (currentRoute !is PlayDetailRoute || queueDismiss.value == null),
                route = navigator.current(),
            ),
        ) {
            Box(Modifier.fillMaxSize()) {
                CompositionLocalProvider(LocalMiniPlayerBottomPadding provides if (hideDock) 0.dp else dock.heightDp(LocalDensity.current)) {
                    NavDisplay(
                        sceneState = sceneState,
                        navigationEventState = displayState,
                        modifier = Modifier.fillMaxSize(),
                        transitionEffects = NavDisplayTransitionEffects(
                            dimAmount = 0f,
                            blockInputDuringTransition = true
                        ),
                        predictivePopTransitionSpec = { EnterTransition.None togetherWith ExitTransition.None },
                        popTransitionSpec = {
                            appPopTransitionSpec(
                                sharedBackground = sharedBackground,
                                gestureCommitted = motion.hasCommittedGestureExit(initialState.key),
                                coverSettled = coverSettled.value,
                                predictiveBackHandler = predictiveBackHandler,
                            )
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
                NavigationMiniDock(
                    route = currentRoute,
                    previousRoute = previousRoute,
                    measurements = dock,
                    player = player,
                    hidden = hideDock,
                    allowSeek = settings.allowProgressBarSeek,
                    backProgress = motion::visibleBackProgress,
                    backFromRight = motion::activeBackFromRight,
                    sharedBackground = sharedBackground,
                    openingFromMini = openingFromMini.value,
                    onOpen = {
                        if (shouldReturnToExistingPlayer(navigator.current(), backStack.getOrNull(backStack.lastIndex - 1))) {
                            // Desktop-lyrics settings already has a live full player underneath.
                            onBack()
                        } else {
                            flipCover.value = settings.playerCoverAnimation.useFlip()
                            coverSettled.value = true
                            coverTransitionRequested.value = true
                            openingFromMini.value = true
                            navigator.push(PlayDetailRoute(fromMiniPlayer = true))
                        }
                    },
                )
            }
        }
    }
}
