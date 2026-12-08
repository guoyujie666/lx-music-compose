@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package cn.guoyujie666.music.compose.ui.home.tabs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.SelectableDropdownMenuItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.music.LeaderboardItem
import cn.guoyujie666.music.compose.ui.common.AppLoadingIndicator
import cn.guoyujie666.music.compose.ui.common.ExpressivePullToRefreshBox
import cn.guoyujie666.music.compose.ui.common.AddToPlaylistDialog
import cn.guoyujie666.music.compose.ui.common.ExpressiveActionMenu
import cn.guoyujie666.music.compose.ui.common.OnlineSongRow
import cn.guoyujie666.music.compose.ui.home.viewmodel.LeaderboardUiState
import cn.guoyujie666.music.compose.ui.home.viewmodel.LeaderboardViewModel
import cn.guoyujie666.music.compose.ui.home.viewmodel.PlayerViewModel
import cn.guoyujie666.music.compose.ui.home.viewmodel.SettingsViewModel
import cn.guoyujie666.music.compose.ui.home.viewmodel.UserListViewModel
import cn.guoyujie666.music.compose.ui.home.viewmodel.leaderboardSources
import cn.guoyujie666.music.compose.ui.home.LocalMiniPlayerBottomPadding
import cn.guoyujie666.music.compose.ui.i18n.t
import coil3.compose.AsyncImage
import kotlinx.coroutines.flow.first

@Composable
fun LeaderboardTab(
    onPlay: (MusicInfo) -> Unit = {},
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

    Column(modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = 760.dp).fillMaxSize()) {
            LeaderboardHeader(
                state = state,
                useAlias = settings.sourceNameType == "alias",
                onSelectSource = viewModel::selectSource,
                onSelectBoard = viewModel::selectBoard,
            )
            key(state.selectedSource, state.selectedBoard?.id) {
                LeaderboardSongs(
                    state = state,
                    current = currentTrack?.musicInfo,
                    showAlbum = settings.listIsShowAlbumName,
                    showDuration = settings.listIsShowInterval,
                    onPlay = onPlay,
                    onPlayLater = { player.addToTempPlayList(it) },
                    onAdd = { pendingSong = it },
                    onRefresh = viewModel::refresh,
                    onLoadMore = viewModel::loadMore,
                )
            }
        }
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
private fun LeaderboardHeader(
    state: LeaderboardUiState,
    useAlias: Boolean,
    onSelectSource: (String) -> Unit,
    onSelectBoard: (LeaderboardItem) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val board = state.selectedBoard
    var sourcesExpanded by remember { mutableStateOf(false) }
    var boardsExpanded by remember(state.selectedSource) { mutableStateOf(false) }
    val sourceLabel: @Composable (String) -> String = { source ->
        t(if (useAlias) "source_alias_$source" else "src_$source")
    }
    val source = t("source")
    // SelectableDropdownMenuItem already contributes 4 dp on each horizontal edge.
    val choiceMenuPadding = PaddingValues(vertical = 4.dp)
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                t("tab_leaderboard"),
                modifier = Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Box {
                FilledTonalButton(
                    onClick = { sourcesExpanded = true },
                    modifier = Modifier.widthIn(max = 172.dp).semantics { stateDescription = source },
                    contentPadding = PaddingValues(horizontal = 12.dp),
                ) {
                    Icon(Icons.Rounded.CloudQueue, null, Modifier.size(18.dp))
                    Text(
                        sourceLabel(state.selectedSource),
                        modifier = Modifier.padding(start = 6.dp).weight(1f, fill = false),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Icon(Icons.Rounded.ArrowDropDown, null)
                }
                ExpressiveActionMenu(
                    expanded = sourcesExpanded,
                    onDismiss = { sourcesExpanded = false },
                    contentPadding = choiceMenuPadding,
                ) {
                    leaderboardSources.forEach { id ->
                        LeaderboardChoice(sourceLabel(id), selected = id == state.selectedSource) {
                            sourcesExpanded = false
                            onSelectSource(id)
                        }
                    }
                }
            }
        }

        Box {
            Surface(
                onClick = { boardsExpanded = true },
                enabled = state.boards.isNotEmpty(),
                shape = MaterialTheme.shapes.extraLarge,
                color = scheme.primaryContainer,
                contentColor = scheme.onPrimaryContainer,
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Surface(
                        modifier = Modifier.size(52.dp),
                        shape = MaterialTheme.shapes.large,
                        color = scheme.primary,
                        contentColor = scheme.onPrimary,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.BarChart, null)
                            board?.pic?.takeIf(String::isNotBlank)?.let { picture ->
                                AsyncImage(picture, contentDescription = null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
                            }
                        }
                    }
                    Column(Modifier.weight(1f)) {
                        Text(t("board"), style = MaterialTheme.typography.labelMedium)
                        Text(
                            board?.name ?: t(if (state.isLoading) "loading" else "no_boards"),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (state.boards.isNotEmpty()) Icon(Icons.Rounded.ArrowDropDown, null)
                }
            }
            ExpressiveActionMenu(
                expanded = boardsExpanded,
                onDismiss = { boardsExpanded = false },
                contentPadding = choiceMenuPadding,
            ) {
                state.boards.forEach { option ->
                    LeaderboardChoice(option.name, selected = option.id == board?.id) {
                        boardsExpanded = false
                        onSelectBoard(option)
                    }
                }
            }
        }
    }
}

@Composable
private fun LeaderboardChoice(label: String, selected: Boolean, onClick: () -> Unit) {
    SelectableDropdownMenuItem(
        selected = selected,
        onClick = onClick,
        text = { Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        shapes = MenuDefaults.itemShapes(selectedShape = MaterialTheme.shapes.large),
        leadingIcon = { Box(Modifier.size(MenuDefaults.LeadingIconSize)) },
        selectedLeadingIcon = { Icon(Icons.Rounded.Check, null) },
    )
}

@Composable
private fun LeaderboardSongs(
    state: LeaderboardUiState,
    current: MusicInfo?,
    showAlbum: Boolean,
    showDuration: Boolean,
    onPlay: (MusicInfo) -> Unit,
    onPlayLater: (MusicInfo) -> Unit,
    onAdd: (MusicInfo) -> Unit,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
) {
    val listState = rememberLazyListState()
    LaunchedEffect(state.songs.size, state.canLoadMore, state.isLoading, state.hasError) {
        if (state.canLoadMore && !state.isLoading && !state.hasError) {
            snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull { it.key is Int }?.index }
                .first { it != null && it >= state.songs.size - 5 }
            onLoadMore()
        }
    }
    ExpressivePullToRefreshBox(isRefreshing = state.isRefreshing, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 12.dp + LocalMiniPlayerBottomPadding.current),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
        ) {
            if (state.songs.isEmpty()) {
                item {
                    Box(Modifier.fillParentMaxSize(), contentAlignment = Alignment.Center) {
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
                        onPlay = { onPlay(song) },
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
    val (fill, ink) = when (rank) {
        1 -> scheme.primary to scheme.onPrimary
        2 -> scheme.secondaryContainer to scheme.onSecondaryContainer
        3 -> scheme.tertiaryContainer to scheme.onTertiaryContainer
        else -> scheme.surfaceContainer to scheme.onSurfaceVariant
    }
    Surface(shape = MaterialTheme.shapes.medium, color = fill, contentColor = ink) {
        Box(Modifier.widthIn(min = 36.dp).padding(horizontal = 4.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
            Text(rank.toString(), style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}
