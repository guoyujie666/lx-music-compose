package cn.guoyujie666.music.compose.ui.home

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.automirrored.rounded.MenuOpen
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material3.IconButton
import androidx.compose.material3.WideNavigationRailValue
import androidx.compose.material3.rememberWideNavigationRailState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.ShortNavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.WideNavigationRail
import androidx.compose.material3.WideNavigationRailItem
import androidx.compose.material3.WideNavigationRailItemDefaults
import androidx.compose.material3.WideNavigationRailState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.ui.common.MiniPlayer
import cn.guoyujie666.music.compose.ui.home.tabs.LeaderboardTab
import cn.guoyujie666.music.compose.ui.home.tabs.MyListTab
import cn.guoyujie666.music.compose.ui.home.tabs.SearchTab
import cn.guoyujie666.music.compose.ui.home.tabs.SettingsTab
import cn.guoyujie666.music.compose.ui.home.tabs.SongListTab
import cn.guoyujie666.music.compose.ui.home.viewmodel.PlayerViewModel
import cn.guoyujie666.music.compose.ui.home.viewmodel.SettingsViewModel
import cn.guoyujie666.music.compose.ui.i18n.t
import cn.guoyujie666.music.compose.ui.navigation.HomeRoute
import cn.guoyujie666.music.compose.ui.navigation.Navigator
import cn.guoyujie666.music.compose.ui.navigation.SonglistDetailRoute
import cn.guoyujie666.music.compose.ui.playdetail.components.pageSurfaceColor
import cn.guoyujie666.music.compose.ui.theme.rememberWindowLayoutInfo

private val tabIcons = listOf(
    Icons.Outlined.Search to Icons.Filled.Search,
    Icons.Outlined.Album to Icons.Filled.Album,
    Icons.Outlined.BarChart to Icons.Filled.BarChart,
    Icons.Outlined.FavoriteBorder to Icons.Filled.Favorite,
    Icons.Outlined.Settings to Icons.Filled.Settings,
)

// Home lists can scroll beneath the player and still scroll their last row above it.
internal val LocalMiniPlayerBottomPadding = staticCompositionLocalOf { 0.dp }

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun HomeScreen(navigator: Navigator, onDockMeasured: (widthPx: Int, bottomAboveSafe: Dp) -> Unit) {
    val player: PlayerViewModel = hiltViewModel()
    val preferences: SettingsViewModel = hiltViewModel()
    val settings by preferences.settings.collectAsStateWithLifecycle()
    val hideDock = settings.autoHidePlayBar && WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val isWide = rememberWindowLayoutInfo().showNavigationRail
    val labels = listOf(t("tab_search"), t("tab_songlist"), t("tab_leaderboard"), t("tab_library"), t("tab_settings"))
    val pager = rememberPagerState(pageCount = { labels.size })
    val tabStates = rememberSaveableStateHolder()
    // Only taps are navigation requests. Restoring the pager must not replay a tab switch.
    var requestedTab by remember { mutableIntStateOf(-1) }
    val selectedTab = requestedTab.takeIf { it >= 0 } ?: pager.settledPage
    val searchPageActive = selectedTab == 0 && pager.currentPage == 0 && navigator.current() == HomeRoute

    // Navigation-bar destinations switch with a fade-through, not the pager's lateral slide.
    val pageFade = remember { Animatable(1f) }
    val motion = MaterialTheme.motionScheme
    val fadeOutSpec = motion.fastEffectsSpec<Float>()
    val fadeInSpec = motion.defaultEffectsSpec<Float>()
    LaunchedEffect(requestedTab) {
        val target = requestedTab
        if (target < 0) {
            pageFade.snapTo(1f)
            return@LaunchedEffect
        }
        try {
            if (pager.currentPage == target && !pager.isScrollInProgress) return@LaunchedEffect
            pageFade.animateTo(0f, fadeOutSpec)
            pager.scrollToPage(target)
            pageFade.animateTo(1f, fadeInSpec)
        } finally {
            if (requestedTab == target) requestedTab = -1
        }
    }

    val playSong: (MusicInfo) -> Unit = { song ->
        try { player.playSong(song) } catch (_: Exception) {}
    }
    val openList: (String, String) -> Unit = { id, source -> navigator.push(SonglistDetailRoute(id, source)) }

    var contentWidth by remember { mutableIntStateOf(0) }
    Row(Modifier.fillMaxSize()) {
        if (isWide) {
            HomeWideNavigationRail(labels, selectedTab, onSelect = { requestedTab = it })
        }
        Scaffold(
            modifier = Modifier.weight(1f).onSizeChanged { contentWidth = it.width },
            containerColor = pageSurfaceColor(),
            contentColor = MaterialTheme.colorScheme.onSurface,
            bottomBar = {
                if (!isWide && !hideDock) HomeNavigationBar(labels, selectedTab, onSelect = { requestedTab = it })
            },
        ) { padding ->
            val dockBottom = padding.calculateBottomPadding()
            val safeBottom = WindowInsets.safeDrawing.asPaddingValues().calculateBottomPadding()
            SideEffect {
                if (contentWidth > 0 && !hideDock) {
                    onDockMeasured(contentWidth, (dockBottom - safeBottom).coerceAtLeast(0.dp))
                }
            }
            val playerPadding = if (hideDock) 0.dp else LocalMiniPlayerBottomPadding.current + (safeBottom - dockBottom).coerceAtLeast(0.dp)
            Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
                CompositionLocalProvider(LocalMiniPlayerBottomPadding provides playerPadding) {
                    HorizontalPager(
                        state = pager,
                        userScrollEnabled = settings.homePageScroll,
                        modifier = Modifier.fillMaxSize().graphicsLayer {
                            alpha = pageFade.value
                            val scale = 0.96f + 0.04f * pageFade.value
                            scaleX = scale
                            scaleY = scale
                        },
                    ) { page ->
                        tabStates.SaveableStateProvider(page) {
                            when (page) {
                                0 -> SearchTab(
                                    onSongListClick = openList,
                                    onPlay = playSong,
                                    onPlayLater = { player.addToTempPlayList(it) },
                                    isActivePage = searchPageActive,
                                )
                                1 -> SongListTab(onSongListClick = openList)
                                2 -> LeaderboardTab()
                                3 -> MyListTab(isActivePage = pager.settledPage == 3)
                                4 -> SettingsTab(navigator)
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Material's wide rail reserves a fixed gap after its header and places all of
 * its children without scrolling. On a short landscape window the last entries
 * can therefore fall outside the rail. Keep its native tall layout; on compact
 * heights present a single bounded column with a fixed menu and scrolling items.
 */
internal fun needsCompactHomeRail(availableHeight: Dp, fontScale: Float): Boolean =
    availableHeight < 540.dp + 80.dp * (fontScale - 1f).coerceAtLeast(0f)

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalFoundationApi::class)
@Composable
internal fun HomeWideNavigationRail(
    labels: List<String>,
    selectedTab: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    state: WideNavigationRailState = rememberWideNavigationRailState(),
) {
    val scope = rememberCoroutineScope()
    val expanded = state.targetValue == WideNavigationRailValue.Expanded
    val insets = WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.Start)
    val padding = insets.asPaddingValues()
    val fontScale = LocalDensity.current.fontScale
    val header: @Composable (Modifier) -> Unit = { headerModifier ->
        IconButton(
            onClick = { scope.launch { state.toggle() } },
            modifier = headerModifier,
        ) {
            Icon(
                if (expanded) Icons.AutoMirrored.Rounded.MenuOpen else Icons.Rounded.Menu,
                t(if (expanded) "nav_collapse" else "nav_expand"),
            )
        }
    }
    BoxWithConstraints(modifier.fillMaxHeight()) {
        val compact = needsCompactHomeRail(
            (maxHeight - padding.calculateTopPadding() - padding.calculateBottomPadding()).coerceAtLeast(0.dp),
            fontScale,
        )
        if (!compact) {
            WideNavigationRail(
                modifier = Modifier.fillMaxHeight(),
                state = state,
                header = { header(Modifier.padding(start = 24.dp)) },
                windowInsets = insets,
            ) {
                labels.forEachIndexed { index, label ->
                    val selected = selectedTab == index
                    WideNavigationRailItem(
                        railExpanded = expanded,
                        selected = selected,
                        onClick = { onSelect(index) },
                        icon = { HomeTabIcon(index, selected) },
                        label = { HomeTabLabel(label) },
                    )
                }
            }
        } else {
            val scroll = rememberScrollState()
            val requesters = remember(labels.size) { List(labels.size) { BringIntoViewRequester() } }
            WideNavigationRail(
                modifier = Modifier.fillMaxHeight(),
                state = state,
                // No separate Material header, hence no fixed header-to-item gap.
                windowInsets = insets,
                contentPadding = PaddingValues(vertical = 4.dp),
            ) {
                Column(
                    modifier = Modifier.fillMaxHeight(),
                    horizontalAlignment = if (expanded) Alignment.Start else Alignment.CenterHorizontally,
                ) {
                    header(if (expanded) Modifier.padding(start = 16.dp) else Modifier)
                    Column(
                        modifier = Modifier.weight(1f, fill = false).verticalScroll(scroll),
                        horizontalAlignment = if (expanded) Alignment.Start else Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(0.dp),
                    ) {
                        labels.forEachIndexed { index, label ->
                            val selected = selectedTab == index
                            WideNavigationRailItem(
                                railExpanded = expanded,
                                selected = selected,
                                onClick = { onSelect(index) },
                                modifier = Modifier.bringIntoViewRequester(requesters[index]),
                                icon = { HomeTabIcon(index, selected) },
                                label = { HomeTabLabel(label) },
                                indicatorPadding = WideNavigationRailItemDefaults.indicatorPadding(
                                    railExpanded = expanded,
                                    expandedPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                ),
                            )
                        }
                    }
                }
            }
            // A swipe to a different tab (or a restored selection) can select an
            // item outside the scroll viewport. Scroll it in after measurement.
            LaunchedEffect(selectedTab, expanded, maxHeight, fontScale) {
                withFrameNanos { }
                requesters.getOrNull(selectedTab)?.bringIntoView()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun HomeNavigationBar(labels: List<String>, selectedTab: Int, onSelect: (Int) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val colors = ShortNavigationBarItemDefaults.colors(
        selectedIconColor = scheme.onSecondaryContainer,
        selectedTextColorTopIconPosition = scheme.onSurface,
        selectedIndicatorColor = scheme.secondaryContainer,
        unselectedIconColor = scheme.onSurfaceVariant,
        unselectedTextColor = scheme.onSurfaceVariant,
    )
    // Let the bar fill the available width itself so its equal-width cells can narrow.
    ShortNavigationBar(containerColor = scheme.surfaceContainer) {
        labels.forEachIndexed { index, label ->
            val selected = selectedTab == index
            ShortNavigationBarItem(
                selected = selected,
                onClick = { onSelect(index) },
                icon = { HomeTabIcon(index, selected) },
                label = { HomeTabLabel(label) },
                colors = colors,
            )
        }
    }
}

@Composable
private fun HomeTabIcon(index: Int, selected: Boolean) {
    val (outline, filled) = tabIcons[index]
    Icon(if (selected) filled else outline, contentDescription = null)
}

@Composable
private fun HomeTabLabel(label: String) {
    Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
internal fun HomeMiniPlayer(player: PlayerViewModel, allowSeek: Boolean, onOpenPlayer: () -> Unit, modifier: Modifier, interactive: Boolean = true) {
    val current by player.currentMusicInfo.collectAsStateWithLifecycle()
    val isPlaying by player.isPlaying.collectAsStateWithLifecycle()
    val isLoading by player.isLoading.collectAsStateWithLifecycle()
    val progress by player.progress.collectAsStateWithLifecycle()
    val lyricLines by player.lyricLines.collectAsStateWithLifecycle()
    val song = current?.musicInfo
    val track = song?.let { Triple(it.source, it.id, it.meta.songId) }
    key(track) {
        MiniPlayer(
            song = song,
            progress = progress,
            isPlaying = isPlaying,
            isLoading = isLoading,
            lyricLines = lyricLines,
            positionProvider = player::lyricPlaybackPosition,
            allowSeek = allowSeek && interactive,
            onPlayPause = { if (interactive) player.togglePlay() },
            onNext = { if (interactive) player.playNext() },
            onSeek = { position ->
                val playing = player.currentMusicInfo.value?.musicInfo
                if (interactive && !player.isLoading.value && playing != null && track == Triple(playing.source, playing.id, playing.meta.songId)) {
                    player.seekTo(position)
                }
            },
            onOpen = { if (interactive) onOpenPlayer() },
            modifier = modifier,
        )
    }
}
