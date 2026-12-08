@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
)

package cn.guoyujie666.music.compose.ui.home.tabs

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ManageSearch
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.ui.common.*
import cn.guoyujie666.music.compose.ui.home.LocalMiniPlayerBottomPadding
import cn.guoyujie666.music.compose.ui.home.viewmodel.*
import cn.guoyujie666.music.compose.ui.i18n.t
import kotlinx.coroutines.flow.first

@Composable
fun SearchTab(
    onPlay: (MusicInfo) -> Unit = {},
    modifier: Modifier = Modifier,
    onSongListClick: (listId: String, source: String) -> Unit = { _, _ -> },
    onPlayLater: (MusicInfo) -> Unit = {},
    viewModel: SearchViewModel = hiltViewModel(),
    isActivePage: Boolean = true,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val settingsVM: SettingsViewModel = hiltViewModel()
    val settings by settingsVM.settings.collectAsStateWithLifecycle()
    val player: PlayerViewModel = hiltViewModel()
    val current by player.currentMusicInfo.collectAsStateWithLifecycle()
    val library: UserListViewModel = hiltViewModel()
    val lists by library.userLists.collectAsStateWithLifecycle()
    var pendingSong by remember { mutableStateOf<MusicInfo?>(null) }
    var focused by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val playerPadding = LocalMiniPlayerBottomPadding.current
    val editingSearch = isActivePage && focused
    LaunchedEffect(isActivePage, focused) {
        // The pager can keep this tab composed after navigating away.
        if (!isActivePage && focused) focus.clearFocus(force = true)
    }
    val submit: (String) -> Unit = { word ->
        if (word.isNotBlank()) {
            viewModel.search(word)
            focus.clearFocus()
        }
    }
    BackHandler(enabled = editingSearch) { focus.clearFocus() }

    Column(modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.widthIn(max = 900.dp).fillMaxSize()) {
            var inputHeight by remember { mutableIntStateOf(0) }
            Column(Modifier.fillMaxSize()) {
                SearchInput(
                    query = state.query,
                    onQueryChange = viewModel::onQueryChange,
                    onSearch = { submit(state.query) },
                    onClear = viewModel::clearResults,
                    focused = editingSearch,
                    onFocusChanged = { focused = it },
                    onBack = { focus.clearFocus() },
                    modifier = Modifier.onSizeChanged { inputHeight = it.height },
                )
                SearchFilters(
                    type = state.searchType,
                    source = state.selectedSource,
                    useAlias = settings.sourceNameType == "alias",
                    onTypeChange = viewModel::setSearchType,
                    onSourceChange = viewModel::selectSource,
                )
                if (editingSearch || !state.hasSearched) {
                    SearchDiscovery(
                        state = state,
                        showHot = settings.searchIsShowHotSearch,
                        showHistory = settings.searchIsShowHistorySearch,
                        onSearch = submit,
                        onRemoveHistory = viewModel::removeHistory,
                        onClearHistory = viewModel::clearHistory,
                    )
                } else {
                    SearchResults(
                        state = state,
                        current = current?.musicInfo,
                        showAlbum = settings.listIsShowAlbumName,
                        showDuration = settings.listIsShowInterval,
                        showSource = settings.listIsShowSource,
                        onPlay = onPlay,
                        onPlayLater = onPlayLater,
                        onAdd = { pendingSong = it },
                        onOpenList = onSongListClick,
                        onRefresh = viewModel::refresh,
                        onLoadMore = viewModel::loadMore,
                        onRetry = viewModel::retry,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            if (editingSearch && state.query.isNotBlank() && inputHeight > 0) {
                val anchor = with(LocalDensity.current) { inputHeight.toDp() }
                Box(
                    Modifier.matchParentSize().imePadding()
                        .padding(start = 16.dp, end = 16.dp, top = anchor - 4.dp, bottom = maxOf(8.dp, playerPadding)),
                ) {
                    SearchSuggestionsDropdown(
                        query = state.query,
                        suggestions = state.suggestions,
                        onSearch = submit,
                    )
                }
            }
        }
    }
    pendingSong?.let { song ->
        AddToPlaylistDialog(
            song = song,
            userLists = lists,
            songCounts = mapOf(
                "default" to player.getDefaultList().size,
                "love" to library.getSongCount("love"),
            ) + lists.associate { it.id to library.getSongCount(it.id) },
            onDismiss = { pendingSong = null },
            onAddToList = { id ->
                if (id == "default") player.addToTempPlayList(song) else library.addSong(id, song)
                pendingSong = null
            },
            onCreateList = { library.createList(it) },
        )
    }
}

@Composable
internal fun SearchInput(
    query: String,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onClear: () -> Unit,
    focused: Boolean,
    onFocusChanged: (Boolean) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    TextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
            .onFocusChanged { onFocusChanged(it.isFocused) },
        singleLine = true,
        label = { Text(t("tab_search")) },
        placeholder = { Text(t("search_placeholder"), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = {
            IconButton(onClick = if (focused) onBack else onSearch) {
                Icon(if (focused) Icons.AutoMirrored.Rounded.ArrowBack else Icons.Rounded.Search,
                    t(if (focused) "back" else "tab_search"))
            }
        },
        trailingIcon = {
            Row {
                if (query.isNotEmpty()) IconButton(onClick = onClear) {
                    Icon(Icons.Rounded.Close, t("library_clear_search"))
                }
                if (focused && query.isNotBlank()) FilledIconButton(onClick = onSearch) {
                    Icon(Icons.Rounded.Search, t("tab_search"))
                }
            }
        },
        shape = MaterialTheme.shapes.extraLarge,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = scheme.primaryContainer.copy(alpha = 0.65f),
            unfocusedContainerColor = scheme.surfaceContainerHigh,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSearch() }),
    )
}

@Composable
private fun SearchFilters(type: Int, source: String, useAlias: Boolean, onTypeChange: (Int) -> Unit, onSourceChange: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val sourceName: @Composable (String) -> String = { id ->
        if (id == "all") t("src_all") else t(if (useAlias) "source_alias_$id" else "src_$id")
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
            FilledTonalToggleButton(
                checked = type == 0, onCheckedChange = { if (it) onTypeChange(0) },
                shapes = ButtonGroupDefaults.connectedLeadingButtonShapes(),
                modifier = Modifier.weight(1f).semantics { role = Role.RadioButton },
                contentPadding = PaddingValues(horizontal = 8.dp),
            ) { Text(t("music"), maxLines = 1) }
            FilledTonalToggleButton(
                checked = type == 1, onCheckedChange = { if (it) onTypeChange(1) },
                shapes = ButtonGroupDefaults.connectedTrailingButtonShapes(),
                modifier = Modifier.weight(1f).semantics { role = Role.RadioButton },
                contentPadding = PaddingValues(horizontal = 8.dp),
            ) { Text(t("songlist"), maxLines = 1) }
        }
        Box(Modifier.weight(0.9f)) {
            FilledTonalButton(
                onClick = { expanded = true }, modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 12.dp),
            ) {
                Icon(Icons.Rounded.CloudQueue, null, Modifier.size(18.dp))
                Text(sourceName(source), Modifier.padding(start = 6.dp).weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(Icons.Rounded.ArrowDropDown, null)
            }
            ExpressiveActionMenu(expanded, { expanded = false }, contentPadding = PaddingValues(vertical = 4.dp)) {
                listOf("all", "kw", "kg", "tx", "wy", "mg").forEach { id ->
                    SelectableDropdownMenuItem(
                        selected = source == id,
                        onClick = { expanded = false; onSourceChange(id) },
                        text = { Text(sourceName(id)) },
                        shapes = MenuDefaults.itemShapes(selectedShape = MaterialTheme.shapes.large),
                        leadingIcon = { Box(Modifier.size(MenuDefaults.LeadingIconSize)) },
                        selectedLeadingIcon = { Icon(Icons.Rounded.Check, null) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchSuggestionsDropdown(query: String, suggestions: List<String>, onSearch: (String) -> Unit) {
    val words = remember(query, suggestions) { (listOf(query.trim()) + suggestions).distinct() }
    val title = t("search_suggestions")
    Surface(
        modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp).semantics { paneTitle = title },
        shape = MaterialTheme.shapes.largeIncreased,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shadowElevation = 8.dp,
    ) {
        LazyColumn(
            contentPadding = PaddingValues(4.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            itemsIndexed(words, key = { _, word -> word }) { index, word ->
                SegmentedListItem(
                    onClick = { onSearch(word) },
                    modifier = Modifier.fillMaxWidth(),
                    shapes = ListItemDefaults.segmentedShapes(index, words.size),
                    leadingContent = { Icon(Icons.Rounded.Search, null) },
                    colors = ListItemDefaults.segmentedColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ),
                ) {
                    Text(word, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun SearchDiscovery(
    state: SearchUiState,
    showHot: Boolean,
    showHistory: Boolean,
    onSearch: (String) -> Unit,
    onRemoveHistory: (String) -> Unit,
    onClearHistory: () -> Unit,
) {
    var editingHistory by rememberSaveable { mutableStateOf(false) }
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp + LocalMiniPlayerBottomPadding.current),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        if (showHistory && state.searchHistory.isNotEmpty()) {
            item {
                Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.History, null, Modifier.size(20.dp), tint = scheme.primary)
                    Text(t("recent"), Modifier.weight(1f).padding(start = 8.dp).semantics { heading() },
                        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    TextButton(onClick = { editingHistory = !editingHistory }) { Text(t(if (editingHistory) "done" else "search_manage_history")) }
                    IconButton(onClick = { confirmClear = true }) { Icon(Icons.Rounded.DeleteSweep, t("search_clear_history")) }
                }
            }
            if (editingHistory) {
                itemsIndexed(state.searchHistory, key = { _, word -> "history:$word" }) { index, word ->
                    SegmentedListItem(
                        onClick = { onSearch(word) },
                        shapes = ListItemDefaults.segmentedShapes(index, state.searchHistory.size),
                        leadingContent = { Icon(Icons.Rounded.History, null) },
                        trailingContent = {
                            IconButton(onClick = { onRemoveHistory(word) }) { Icon(Icons.Rounded.Close, t("search_remove_history", "word" to word)) }
                        },
                    ) { Text(word, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
            } else {
                item {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        state.searchHistory.forEach { word ->
                            SuggestionChip(onClick = { onSearch(word) }, label = { Text(word, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                shape = MaterialTheme.shapes.large,
                                colors = SuggestionChipDefaults.suggestionChipColors(containerColor = scheme.surfaceContainer), border = null)
                        }
                    }
                }
            }
        }
        if (showHot && state.hotSearches.isNotEmpty()) {
            item { SearchSectionTitle(t("trending_now"), hot = true) }
            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.hotSearches.take(20).forEachIndexed { index, word ->
                        SuggestionChip(
                            onClick = { onSearch(word) },
                            label = { Text(word, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            icon = { Text("${index + 1}", color = if (index < 3) scheme.primary else scheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium) },
                            shape = MaterialTheme.shapes.large,
                            colors = SuggestionChipDefaults.suggestionChipColors(containerColor = if (index < 3) scheme.secondaryContainer else scheme.surfaceContainer),
                            border = null,
                        )
                    }
                }
            }
        }
        if ((!showHistory || state.searchHistory.isEmpty()) && (!showHot || state.hotSearches.isEmpty())) {
            item {
                Column(Modifier.fillMaxWidth().padding(vertical = 48.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.ManageSearch, null, Modifier.size(48.dp), tint = scheme.primary)
                    Text(t("search_start"), style = MaterialTheme.typography.titleMedium)
                    Text(t("search_placeholder"), color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        icon = { Icon(Icons.Rounded.DeleteSweep, null) },
        title = { Text(t("search_clear_history")) },
        text = { Text(t("search_clear_history_message")) },
        confirmButton = { TextButton(onClick = { confirmClear = false; editingHistory = false; onClearHistory() }) { Text(t("clear")) } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text(t("cancel")) } },
    )
}

@Composable
private fun SearchSectionTitle(text: String, hot: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(if (hot) Icons.Rounded.LocalFireDepartment else Icons.Rounded.Search, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
        Text(text, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun SearchResults(
    state: SearchUiState,
    current: MusicInfo?,
    showAlbum: Boolean,
    showDuration: Boolean,
    showSource: Boolean,
    onPlay: (MusicInfo) -> Unit,
    onPlayLater: (MusicInfo) -> Unit,
    onAdd: (MusicInfo) -> Unit,
    onOpenList: (String, String) -> Unit,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val empty = if (state.searchType == 1) state.songlistResults.isEmpty() else state.results.isEmpty()
    val bottomPadding = 16.dp + LocalMiniPlayerBottomPadding.current
    Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(state.submittedQuery, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!state.isSearching) Text(t(if (state.searchType == 1) "playlists_count" else "results_count", "n" to "${if (state.searchType == 1) state.songlistResults.size else state.total}"),
                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
        }
        ExpressivePullToRefreshBox(isRefreshing = state.isRefreshing, onRefresh = onRefresh, modifier = Modifier.weight(1f)) {
            when {
                state.isSearching && empty -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { AppLoadingIndicator() }
                empty -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 24.dp, top = 24.dp, end = 24.dp, bottom = bottomPadding)) {
                    item {
                        Column(Modifier.fillMaxWidth().padding(top = 48.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Icon(if (state.error != null) Icons.Rounded.CloudOff else Icons.Rounded.SearchOff, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
                            Text(t(if (state.error != null) "load_failed" else "no_results", "q" to state.submittedQuery), style = MaterialTheme.typography.bodyLarge)
                            if (state.error != null) FilledTonalButton(onClick = onRetry) { Text(t("retry")) }
                        }
                    }
                }
                state.searchType == 1 -> {
                    val grid = rememberLazyGridState()
                    LaunchedEffect(state.requestId) { grid.scrollToItem(0) }
                    LaunchedEffect(grid, state.songlistResults.size, state.hasMore, state.isLoading, state.isSearching, state.isRefreshing, state.pageError) {
                        if (state.hasMore && !state.isLoading && !state.isSearching && !state.isRefreshing && state.pageError == null) {
                            snapshotFlow { grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
                                .first { it >= state.songlistResults.size - 4 }
                            onLoadMore()
                        }
                    }
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(130.dp), state = grid, modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottomPadding),
                        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        gridItems(state.songlistResults, key = { "${it.source}:${it.id}" }) { item ->
                            SongListCardExpressive(item, { onOpenList(item.id, item.source) })
                        }
                        item(span = { GridItemSpan(maxLineSpan) }) { SearchResultFooter(state, onRetry) }
                    }
                }
                else -> {
                    val list = rememberLazyListState()
                    LaunchedEffect(state.requestId) { list.scrollToItem(0) }
                    LaunchedEffect(list, state.results.size, state.hasMore, state.isLoading, state.isSearching, state.isRefreshing, state.pageError) {
                        if (state.hasMore && !state.isLoading && !state.isSearching && !state.isRefreshing && state.pageError == null) {
                            snapshotFlow { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
                                .first { it >= state.results.size - 5 }
                            onLoadMore()
                        }
                    }
                    LazyColumn(
                        Modifier.fillMaxSize(), state = list,
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottomPadding),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        itemsIndexed(state.results, key = { _, song -> "${song.source}:${song.id}" }) { index, song ->
                            OnlineSongRow(
                                song = song, index = index, count = state.results.size,
                                current = current?.id == song.id && current.source == song.source,
                                showAlbum = showAlbum, showDuration = showDuration,
                                onPlay = { onPlay(song) }, onPlayLater = { onPlayLater(song) }, onAdd = { onAdd(song) },
                                leading = {
                                    Column(Modifier.widthIn(min = 28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text("${index + 1}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        if (showSource && state.selectedSource == "all") SourceBadge(song.source)
                                    }
                                },
                            )
                        }
                        item { SearchResultFooter(state, onRetry) }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchResultFooter(state: SearchUiState, onRetry: () -> Unit) {
    if (state.isLoading || state.pageError != null) {
        Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
            if (state.pageError != null) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(t("load_failed"), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                FilledTonalButton(onClick = onRetry) { Text(t("retry")) }
            } else AppLoadingIndicator()
        }
    }
}
