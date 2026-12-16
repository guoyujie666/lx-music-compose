package cn.guoyujie666.music.compose.ui.home

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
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
fun HomeScreen(navigator: Navigator, onOpenPlayer: (useFlip: Boolean) -> Unit) {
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

    Row(Modifier.fillMaxSize()) {
        if (isWide) {
            val railState = rememberWideNavigationRailState()
            val railScope = rememberCoroutineScope()
            val railExpanded = railState.targetValue == WideNavigationRailValue.Expanded
            WideNavigationRail(
                modifier = Modifier.fillMaxHeight(),
                state = railState,
                header = {
                    IconButton(
                        onClick = { railScope.launch { railState.toggle() } },
                        modifier = Modifier.padding(start = 24.dp),
                    ) {
                        Icon(
                            if (railExpanded) Icons.AutoMirrored.Rounded.MenuOpen else Icons.Rounded.Menu,
                            t(if (railExpanded) "nav_collapse" else "nav_expand"),
                        )
                    }
                },
            ) {
                labels.forEachIndexed { index, label ->
                    val selected = selectedTab == index
                    WideNavigationRailItem(
                        railExpanded = railExpanded,
                        selected = selected,
                        onClick = { requestedTab = index },
                        icon = { HomeTabIcon(index, selected) },
                        label = { HomeTabLabel(label) },
                    )
                }
            }
        }
        Scaffold(
            modifier = Modifier.weight(1f),
            containerColor = pageSurfaceColor(),
            contentColor = MaterialTheme.colorScheme.onSurface,
            bottomBar = {
                if (!isWide && !hideDock) HomeNavigationBar(labels, selectedTab, onSelect = { requestedTab = it })
            },
        ) { padding ->
            var playerHeight by remember { mutableIntStateOf(0) }
            val playerPadding = if (hideDock) 0.dp else with(LocalDensity.current) { playerHeight.toDp() }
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
                                2 -> LeaderboardTab(onPlay = playSong)
                                3 -> MyListTab(isActivePage = pager.settledPage == 3)
                                4 -> SettingsTab(navigator)
                            }
                        }
                    }
                }
                if (!hideDock) {
                    HomeMiniPlayer(
                        player = player,
                        allowSeek = settings.allowProgressBarSeek,
                        onOpenPlayer = { onOpenPlayer(settings.playerCoverAnimation.useFlip()) },
                        modifier = Modifier.align(Alignment.BottomCenter).onSizeChanged { playerHeight = it.height }
                            .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Horizontal))
                            .padding(horizontal = 12.dp, vertical = 6.dp).widthIn(max = 640.dp),
                    )
                }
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
private fun HomeMiniPlayer(player: PlayerViewModel, allowSeek: Boolean, onOpenPlayer: () -> Unit, modifier: Modifier) {
    val current by player.currentMusicInfo.collectAsStateWithLifecycle()
    val isPlaying by player.isPlaying.collectAsStateWithLifecycle()
    val albumArt by player.albumArt.collectAsStateWithLifecycle()
    val progress by player.progress.collectAsStateWithLifecycle()
    val lyricLines by player.lyricLines.collectAsStateWithLifecycle()
    val song = current?.musicInfo
    val track = song?.let { Triple(it.source, it.id, it.meta.songId) }
    key(track) {
        MiniPlayer(
            song = song,
            albumArt = albumArt,
            progress = progress,
            isPlaying = isPlaying,
            lyricLines = lyricLines,
            positionProvider = player::lyricPlaybackPosition,
            allowSeek = allowSeek,
            onPlayPause = player::togglePlay,
            onNext = player::playNext,
            onSeek = { position ->
                val playing = player.currentMusicInfo.value?.musicInfo
                if (playing != null && track == Triple(playing.source, playing.id, playing.meta.songId)) {
                    player.seekTo(position)
                }
            },
            onOpen = onOpenPlayer,
            modifier = modifier,
        )
    }
}
