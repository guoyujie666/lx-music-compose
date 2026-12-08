@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package cn.guoyujie666.music.compose.ui.home.tabs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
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
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.SelectableDropdownMenuItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.guoyujie666.music.compose.core.music.SongListItem
import cn.guoyujie666.music.compose.ui.common.AppLoadingIndicator
import cn.guoyujie666.music.compose.ui.common.ExpressiveActionMenu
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
    var showImport by rememberSaveable { mutableStateOf(false) }

    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 1000.dp).fillMaxSize()) {
            SongListHeader(
                state = state,
                useAlias = settings.sourceNameType == "alias",
                onSource = viewModel::selectSource,
                onTag = viewModel::selectTag,
                onOpenImport = { showImport = true },
            )
            key(state.selectedSource, state.selectedTagId) {
                SongListGrid(
                    state = state,
                    onOpen = onSongListClick,
                    onRefresh = viewModel::refresh,
                    onLoadMore = viewModel::loadNextPage,
                    onRetry = viewModel::retry,
                    modifier = Modifier.weight(1f),
                )
            }
        }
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

@Composable
private fun SongListHeader(
    state: SongListUiState,
    useAlias: Boolean,
    onSource: (String) -> Unit,
    onTag: (String) -> Unit,
    onOpenImport: () -> Unit,
) {
    val allTags = t("default_tag")
    val selectedTag = state.tags.asSequence().flatMap { it.children.ifEmpty { listOf(it) }.asSequence() }
        .firstOrNull { it.id.isNotBlank() && it.id == state.selectedTagId }?.name ?: allTags
    val sourceLabel: @Composable (String) -> String = { id -> t(if (useAlias) "source_alias_$id" else "src_$id") }

    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                t("tab_songlist"),
                modifier = Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
            )
            FilledTonalIconButton(onClick = onOpenImport) {
                Icon(Icons.Rounded.Link, t("playlist_import"))
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SongListFilter(
                label = t("source"), value = sourceLabel(state.selectedSource), icon = Icons.Rounded.CloudQueue,
                modifier = Modifier.weight(1f),
            ) { close ->
                songListSourceIds.forEach { id ->
                    SongListFilterChoice(sourceLabel(id), id == state.selectedSource) { close(); onSource(id) }
                }
            }
            key(state.selectedSource) {
                SongListFilter(
                    label = t("genre"), value = selectedTag, icon = Icons.Rounded.Category,
                    modifier = Modifier.weight(1f), enabled = !state.isLoadingTags || state.tags.isNotEmpty(),
                ) { close ->
                    SongListFilterChoice(allTags, state.selectedTagId.isEmpty()) { close(); onTag("") }
                    state.tags.forEach { group ->
                        if (group.children.isNotEmpty() && group.name.isNotBlank()) {
                            Text(
                                group.name,
                                modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 2.dp).semantics { heading() },
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        group.children.ifEmpty { listOf(group) }.filter { it.id.isNotBlank() }.forEach { tag ->
                            SongListFilterChoice(tag.name, tag.id == state.selectedTagId) { close(); onTag(tag.id) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SongListFilter(
    label: String,
    value: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable ColumnScope.(() -> Unit) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    Box(modifier) {
        Surface(
            onClick = { expanded = true },
            enabled = enabled,
            modifier = Modifier.fillMaxWidth().semantics { stateDescription = label },
            shape = MaterialTheme.shapes.large,
            color = scheme.secondaryContainer,
            contentColor = scheme.onSecondaryContainer,
        ) {
            Row(
                Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(icon, null, Modifier.size(20.dp))
                Column(Modifier.weight(1f)) {
                    Text(label, style = MaterialTheme.typography.labelSmall)
                    Text(value, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Icon(Icons.Rounded.ArrowDropDown, null, Modifier.size(18.dp))
            }
        }
        val close = { expanded = false }
        ExpressiveActionMenu(expanded, close, contentPadding = PaddingValues(vertical = 4.dp)) { content(close) }
    }
}

@Composable
private fun SongListFilterChoice(label: String, selected: Boolean, onSelect: () -> Unit) {
    SelectableDropdownMenuItem(
        selected = selected,
        onClick = onSelect,
        text = { Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        shapes = MenuDefaults.itemShapes(selectedShape = MaterialTheme.shapes.large),
        leadingIcon = { Box(Modifier.size(MenuDefaults.LeadingIconSize)) },
        selectedLeadingIcon = { Icon(Icons.Rounded.Check, null) },
    )
}

@Composable
private fun SongListGrid(
    state: SongListUiState,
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
                .first { it >= (state.items.lastIndex - 3).coerceAtLeast(0) }
            onLoadMore()
        }
    }
    ExpressivePullToRefreshBox(state.isRefreshing, onRefresh, modifier.fillMaxWidth()) {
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
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 130.dp),
                state = gridState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp + LocalMiniPlayerBottomPadding.current),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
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
        Column {
            Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
                PlaylistArtwork(data.pic, Modifier.matchParentSize())
                if (data.playCount > 0) {
                    Surface(
                        modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp),
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.inverseSurface,
                        contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                    ) {
                        Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.PlayArrow, null, Modifier.size(14.dp))
                            Text(playlistPlayCount(data.playCount), style = MaterialTheme.typography.labelSmall, maxLines = 1)
                        }
                    }
                }
            }
            Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(data.name, style = MaterialTheme.typography.titleSmall, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (data.author.isNotBlank()) {
                    Text(data.author, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
