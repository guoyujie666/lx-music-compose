@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package cn.guoyujie666.music.compose.ui.home.tabs

import cn.guoyujie666.music.compose.core.model.KnownSources
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.ui.common.AppLoadingIndicator
import cn.guoyujie666.music.compose.ui.common.ExpressivePullToRefreshBox
import cn.guoyujie666.music.compose.ui.common.AddToPlaylistDialog
import cn.guoyujie666.music.compose.ui.common.OnlineSongRow
import cn.guoyujie666.music.compose.ui.home.viewmodel.LeaderboardUiState
import cn.guoyujie666.music.compose.ui.home.viewmodel.LeaderboardViewModel
import cn.guoyujie666.music.compose.ui.home.viewmodel.PlayerViewModel
import cn.guoyujie666.music.compose.ui.home.viewmodel.SettingsViewModel
import cn.guoyujie666.music.compose.ui.home.viewmodel.UserListViewModel
import cn.guoyujie666.music.compose.ui.home.viewmodel.leaderboardSources
import cn.guoyujie666.music.compose.ui.home.LocalMiniPlayerBottomPadding
import cn.guoyujie666.music.compose.ui.i18n.t
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.input.nestedscroll.nestedScroll
import cn.guoyujie666.music.compose.ui.common.ChoiceGroup
import cn.guoyujie666.music.compose.ui.common.ChoiceOption
import cn.guoyujie666.music.compose.ui.common.ChoiceSheet
import cn.guoyujie666.music.compose.ui.common.CollectionPickerCard
import cn.guoyujie666.music.compose.ui.common.HomeTopAppBar
import cn.guoyujie666.music.compose.ui.common.SourceMenuButton
import cn.guoyujie666.music.compose.ui.common.swapEntrance
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.toShape
import kotlinx.coroutines.flow.first

@Composable
fun LeaderboardTab(
    modifier: Modifier = Modifier,
    viewModel: LeaderboardViewModel = hiltViewModel(),
) {
    val player: PlayerViewModel = hiltViewModel()
    val settingsViewModel: SettingsViewModel = hiltViewModel()
    val library: UserListViewModel = hiltViewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val settings by settingsViewModel.settings.collectAsStateWithLifecycle()
    val currentTrack by player.currentMusicInfo.collectAsStateWithLifecycle()
    val userLists by library.userLists.collectAsStateWithLifecycle()
    var pendingSong by remember { mutableStateOf<MusicInfo?>(null) }

    val useAlias = settings.sourceNameType == "alias"
    var choosingBoard by remember { mutableStateOf(false) }
    val topBarScroll = TopAppBarDefaults.pinnedScrollBehavior()
    Column(modifier.fillMaxSize().nestedScroll(topBarScroll.nestedScrollConnection), horizontalAlignment = Alignment.CenterHorizontally) {
        HomeTopAppBar(
            title = t("tab_leaderboard"),
            actions = {
                SourceMenuButton(
                    sources = leaderboardSources,
                    selected = state.selectedSource,
                    label = { id -> t(if (useAlias) "source_alias_$id" else "src_$id") },
                    onSelect = viewModel::selectSource,
                    modifier = Modifier.padding(end = 8.dp),
                )
            },
            scrollBehavior = topBarScroll,
        )
        Column(Modifier.widthIn(max = 760.dp).fillMaxSize()) {
            // Bind the click index to the same immutable snapshot that rendered the row.
            val visibleState = state
            key(visibleState.selectedSource, visibleState.selectedBoard?.id) {
                LeaderboardSongs(
                    state = visibleState,
                    onChooseBoard = { choosingBoard = true },
                    current = currentTrack?.musicInfo,
                    showAlbum = settings.listIsShowAlbumName,
                    showDuration = settings.listIsShowInterval,
                    onPlay = { index ->
                        visibleState.selectedBoard?.let { board ->
                            player.playOnlineListSong(
                                "leaderboard:${visibleState.selectedSource}:${board.id}",
                                visibleState.songs, index, settings.listIsClickPlayList,
                            )
                        }
                    },
                    onPlayLater = { player.addToTempPlayList(it) },
                    onAdd = { pendingSong = it },
                    onRefresh = viewModel::refresh,
                    onLoadMore = viewModel::loadMore,
                )
            }
        }
    }

    if (choosingBoard) {
        ChoiceSheet(
            title = t("choose_board"),
            groups = listOf(ChoiceGroup(null, state.boards.map { ChoiceOption(it.id, it.name) })),
            selectedId = state.selectedBoard?.id,
            onDismiss = { choosingBoard = false },
            onSelect = { id ->
                choosingBoard = false
                state.boards.firstOrNull { it.id == id }?.let(viewModel::selectBoard)
            },
        )
    }

    pendingSong?.let { song ->
        AddToPlaylistDialog(
            song = song,
            userLists = userLists,
            songCounts = mapOf(
                "default" to player.getDefaultList().size,
                "love" to library.getSongCount("love"),
            ) + userLists.associate { it.id to library.getSongCount(it.id) },
            onDismiss = { pendingSong = null },
            onAddToList = { listId ->
                if (listId == "default") player.addToTempPlayList(song) else library.addSong(listId, song)
                pendingSong = null
            },
            onCreateList = { name -> library.createList(name) },
        )
    }
}

@Composable
private fun LeaderboardBoardCard(state: LeaderboardUiState, onClick: () -> Unit) {
    val board = state.selectedBoard
    CollectionPickerCard(
        title = board?.name ?: t(if (state.isLoading) "loading" else "no_boards"),
        icon = Icons.Rounded.BarChart,
        overline = t("board"),
        imageUrl = board?.pic,
        enabled = state.boards.isNotEmpty(),
        onClick = onClick,
    )
}

@Composable
private fun LeaderboardSongs(
    state: LeaderboardUiState,
    onChooseBoard: () -> Unit,
    current: MusicInfo?,
    showAlbum: Boolean,
    showDuration: Boolean,
    onPlay: (Int) -> Unit,
    onPlayLater: (MusicInfo) -> Unit,
    onAdd: (MusicInfo) -> Unit,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
) {
    val listState = rememberLazyListState()
    LaunchedEffect(state.songs.size, state.canLoadMore, state.isLoading, state.hasError) {
        if (state.canLoadMore && !state.isLoading && !state.hasError) {
            snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull { it.key is Int }?.key as? Int }
                .first { it != null && it >= state.songs.size - 5 }
            onLoadMore()
        }
    }
    ExpressivePullToRefreshBox(
        isRefreshing = state.isRefreshing,
        onRefresh = onRefresh,
        modifier = Modifier.fillMaxSize().swapEntrance(state.selectedSource to state.selectedBoard?.id),
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 12.dp + LocalMiniPlayerBottomPadding.current),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
        ) {
            item(key = "board-header", contentType = "header") {
                Box(Modifier.padding(top = 4.dp, bottom = 12.dp)) { LeaderboardBoardCard(state, onChooseBoard) }
            }
            if (state.songs.isEmpty()) {
                item {
                    Box(Modifier.fillParentMaxWidth().fillParentMaxHeight(0.6f), contentAlignment = Alignment.Center) {
                        when {
                            state.isRefreshing -> Unit
                            state.isLoading -> LeaderboardLoading()
                            state.hasError -> LeaderboardRetry(onRefresh)
                            else -> Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(Icons.Rounded.MusicNote, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(t("no_songs"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            } else {
                itemsIndexed(state.songs, key = { rank, _ -> rank }) { index, song ->
                    LeaderboardSong(
                        song = song,
                        index = index,
                        count = state.songs.size,
                        current = current?.source == song.source && current.id == song.id,
                        showAlbum = showAlbum,
                        showDuration = showDuration,
                        onPlay = { onPlay(index) },
                        onPlayLater = { onPlayLater(song) },
                        onAdd = { onAdd(song) },
                    )
                }
                if (state.isLoading || state.hasError) {
                    item {
                        Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                            if (state.isLoading) LeaderboardLoading() else LeaderboardRetry(onLoadMore)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LeaderboardLoading() {
    val loading = t("loading")
    AppLoadingIndicator(Modifier.size(40.dp).semantics { stateDescription = loading })
}

@Composable
private fun LeaderboardRetry(onRetry: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(t("load_failed"), color = MaterialTheme.colorScheme.onSurfaceVariant)
        FilledTonalButton(onClick = onRetry) { Text(t("retry")) }
    }
}

@Composable
internal fun LeaderboardSong(
    song: MusicInfo,
    index: Int,
    count: Int,
    current: Boolean,
    showAlbum: Boolean,
    showDuration: Boolean,
    onPlay: () -> Unit,
    onPlayLater: () -> Unit,
    onAdd: () -> Unit,
) {
    OnlineSongRow(
        song, index, count, current, showAlbum, showDuration, onPlay, onPlayLater, onAdd,
        leading = { LeaderboardRank(index + 1) },
    )
}

@Composable
private fun LeaderboardRank(rank: Int) {
    val scheme = MaterialTheme.colorScheme
    // The podium gets M3E shapes and color roles; every other rank stays a quiet number.
    val podium = when (rank) {
        1 -> Triple(MaterialShapes.Sunny, scheme.primary, scheme.onPrimary)
        2 -> Triple(MaterialShapes.Cookie9Sided, scheme.secondaryContainer, scheme.onSecondaryContainer)
        3 -> Triple(MaterialShapes.Clover4Leaf, scheme.tertiaryContainer, scheme.onTertiaryContainer)
        else -> null
    }
    Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
        if (podium != null) {
            val (shape, fill, ink) = podium
            Surface(Modifier.size(36.dp), shape = shape.toShape(), color = fill, contentColor = ink) {
                Box(contentAlignment = Alignment.Center) {
                    Text(rank.toString(), style = MaterialTheme.typography.labelLargeEmphasized, maxLines = 1)
                }
            }
        } else {
            Text(rank.toString(), style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant, maxLines = 1)
        }
    }
}
