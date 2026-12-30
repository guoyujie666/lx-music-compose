@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)

package cn.guoyujie666.music.compose.ui.home.tabs

import cn.guoyujie666.music.compose.core.model.KnownSources
import cn.guoyujie666.music.compose.ui.common.SodaSourceNotice
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PlayArrow
import cn.guoyujie666.music.compose.ui.theme.AppAlertDialog as AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.guoyujie666.music.compose.core.music.SongListItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.input.nestedscroll.nestedScroll
import cn.guoyujie666.music.compose.ui.common.ChoiceGroup
import cn.guoyujie666.music.compose.ui.common.ChoiceOption
import cn.guoyujie666.music.compose.ui.common.ChoiceSheet
import cn.guoyujie666.music.compose.ui.common.HomeTopAppBar
import cn.guoyujie666.music.compose.ui.common.SourceMenuButton
import cn.guoyujie666.music.compose.ui.common.swapEntrance
import cn.guoyujie666.music.compose.ui.common.AppLoadingIndicator
import cn.guoyujie666.music.compose.ui.common.ExpressiveFormField
import cn.guoyujie666.music.compose.ui.common.ExpressivePullToRefreshBox
import cn.guoyujie666.music.compose.ui.common.PlaylistArtwork
import cn.guoyujie666.music.compose.ui.common.playlistPlayCount
import cn.guoyujie666.music.compose.ui.home.viewmodel.SettingsViewModel
import cn.guoyujie666.music.compose.ui.home.viewmodel.SongListUiState
import cn.guoyujie666.music.compose.ui.home.viewmodel.SongListViewModel
import cn.guoyujie666.music.compose.ui.home.viewmodel.songListSourceIds
import cn.guoyujie666.music.compose.ui.home.LocalMiniPlayerBottomPadding
import cn.guoyujie666.music.compose.ui.i18n.t
import kotlinx.coroutines.flow.first

@Composable
fun SongListTab(
    modifier: Modifier = Modifier,
    onSongListClick: (listId: String, source: String) -> Unit = { _, _ -> },
    viewModel: SongListViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val settingsViewModel: SettingsViewModel = hiltViewModel()
    val settings by settingsViewModel.settings.collectAsStateWithLifecycle()
    val sodaActions by settingsViewModel.sodaActions.collectAsStateWithLifecycle()
    var showImport by rememberSaveable { mutableStateOf(false) }
    var choosingTag by remember { mutableStateOf(false) }
    val useAlias = settings.sourceNameType == "alias"
    val topBarScroll = TopAppBarDefaults.pinnedScrollBehavior()

    Column(modifier.fillMaxSize().nestedScroll(topBarScroll.nestedScrollConnection), horizontalAlignment = Alignment.CenterHorizontally) {
        HomeTopAppBar(
            title = t("tab_songlist"),
            actions = {
                SourceMenuButton(
                    sources = songListSourceIds,
                    selected = state.selectedSource,
                    label = { id -> t(if (useAlias) "source_alias_$id" else "src_$id") },
                    onSelect = viewModel::selectSource,
                )
                IconButton(onClick = { showImport = true }) { Icon(Icons.Rounded.Link, t("playlist_import")) }
            },
            scrollBehavior = topBarScroll,
        )
        Column(Modifier.widthIn(max = 1000.dp).fillMaxSize()) {
            SodaSourceNotice(state.selectedSource == KnownSources.SD && ("getSongList" !in sodaActions || "getSongListDetail" !in sodaActions))
            key(state.selectedSource, state.selectedTagId) {
                SongListGrid(
                    state = state,
                    playlistColumns = settings.listPlaylistGridColumns,
                    filter = { SongListTagFilter(state, onClick = { choosingTag = true }) },
                    onOpen = onSongListClick,
                    onRefresh = viewModel::refresh,
                    onLoadMore = viewModel::loadNextPage,
                    onRetry = viewModel::retry,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
    if (choosingTag) {
        val allTags = t("default_tag")
        val groups = listOf(ChoiceGroup(null, listOf(ChoiceOption("", allTags)))) + state.tags.map { group ->
            val options = group.children.ifEmpty { listOf(group) }.filter { it.id.isNotBlank() }.map { ChoiceOption(it.id, it.name) }
            ChoiceGroup(group.name.takeIf { group.children.isNotEmpty() && it.isNotBlank() }, options)
        }.filter { it.options.isNotEmpty() }
        ChoiceSheet(
            title = t("choose_genre"),
            groups = groups,
            selectedId = state.selectedTagId,
            onDismiss = { choosingTag = false },
            onSelect = { id -> choosingTag = false; viewModel.selectTag(id) },
        )
    }
    if (showImport) {
        ImportSongListDialog(
            onDismiss = { showImport = false },
            onOpen = { id ->
                showImport = false
                onSongListClick(id, state.selectedSource)
            },
        )
    }
}

/** Category filter: a filter chip that opens the full category sheet (sources can have 100+ tags). */
@Composable
private fun SongListTagFilter(state: SongListUiState, onClick: () -> Unit) {
    val allTags = t("default_tag")
    val selectedTag = state.tags.asSequence().flatMap { it.children.ifEmpty { listOf(it) }.asSequence() }
        .firstOrNull { it.id.isNotBlank() && it.id == state.selectedTagId }?.name
    val genre = t("genre")
    FilterChip(
        selected = selectedTag != null,
        onClick = onClick,
        enabled = !state.isLoadingTags || state.tags.isNotEmpty(),
        label = { Text(selectedTag ?: allTags, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = { Icon(Icons.Rounded.Category, null, Modifier.size(FilterChipDefaults.IconSize)) },
        trailingIcon = { Icon(Icons.Rounded.ArrowDropDown, null, Modifier.size(FilterChipDefaults.IconSize)) },
        modifier = Modifier.semantics { stateDescription = genre },
    )
}

@Composable
private fun SongListGrid(
    state: SongListUiState,
    playlistColumns: Int,
    filter: @Composable () -> Unit,
    onOpen: (String, String) -> Unit,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val gridState = rememberLazyGridState()
    LaunchedEffect(state.items.size, state.hasMore, state.isLoading, state.isRefreshing, state.error) {
        if (state.items.isNotEmpty() && state.hasMore && !state.isLoading && !state.isRefreshing && state.error == null) {
            snapshotFlow { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
                .first { it - 1 >= (state.items.lastIndex - 3).coerceAtLeast(0) }
            onLoadMore()
        }
    }
    ExpressivePullToRefreshBox(state.isRefreshing, onRefresh, modifier.fillMaxWidth().swapEntrance(state.selectedSource to state.selectedTagId)) {
        if (state.items.isEmpty()) {
            Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.Center) {
                when {
                    state.isRefreshing -> Unit
                    state.isLoading -> AppLoadingIndicator()
                    state.error != null -> SongListRetry(onRetry)
                    else -> Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.AutoMirrored.Rounded.QueueMusic, null, tint = MaterialTheme.colorScheme.primary)
                        Text(t("playlist_empty"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Box(Modifier.padding(horizontal = 16.dp)) { filter() }
        } else {
            LazyVerticalGrid(
                columns = playlistGridCells(playlistColumns),
                state = gridState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 0.dp, bottom = 12.dp + LocalMiniPlayerBottomPadding.current),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "filter", span = { GridItemSpan(maxLineSpan) }) { Box(Modifier.fillMaxWidth()) { filter() } }
                items(state.items, key = { "${it.source}:${it.id}" }) { item ->
                    SongListCardExpressive(
                        data = item,
                        onClick = { onOpen(item.id, item.source.ifBlank { state.selectedSource }) },
                    )
                }
                if ((state.isLoading && !state.isRefreshing) || state.error != null) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                            if (state.error != null) SongListRetry(onRetry) else AppLoadingIndicator()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SongListRetry(onRetry: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(t("load_failed"), color = MaterialTheme.colorScheme.onSurfaceVariant)
        FilledTonalButton(onClick = onRetry) { Text(t("retry")) }
    }
}

@Composable
private fun ImportSongListDialog(onDismiss: () -> Unit, onOpen: (String) -> Unit) {
    var input by rememberSaveable { mutableStateOf("") }
    val open = { input.trim().takeIf(String::isNotEmpty)?.let(onOpen); Unit }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Link, null) },
        title = { Text(t("playlist_import")) },
        text = {
            ExpressiveFormField(
                value = input,
                onValueChange = { input = it },
                label = t("playlist_link_or_id"),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { open() }),
            )
        },
        confirmButton = { Button(onClick = open, enabled = input.isNotBlank()) { Text(t("confirm")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t("cancel")) } },
    )
}

@Composable
internal fun SongListCardExpressive(data: SongListItem, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        BoxWithConstraints {
            val compact = maxWidth < 130.dp
            Column {
                Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
                    PlaylistArtwork(data.pic, Modifier.matchParentSize())
                    if (data.playCount > 0) {
                        Surface(
                            modifier = Modifier.align(Alignment.BottomEnd).padding(if (compact) 4.dp else 8.dp),
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.inverseSurface,
                            contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                        ) {
                            Row(Modifier.padding(horizontal = if (compact) 4.dp else 8.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.PlayArrow, null, Modifier.size(14.dp))
                                Text(playlistPlayCount(data.playCount), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
                Column(Modifier.padding(horizontal = if (compact) 8.dp else 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(data.name, style = MaterialTheme.typography.titleSmall, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (data.author.isNotBlank()) {
                        Text(data.author, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
