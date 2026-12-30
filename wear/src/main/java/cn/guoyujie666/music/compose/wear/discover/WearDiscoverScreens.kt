package cn.guoyujie666.music.compose.wear.discover

import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Leaderboard
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.itemsIndexed
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.AlertDialogContent
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.FilledTonalIconButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ListHeaderDefaults
import androidx.wear.compose.material3.ListSubHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.RevealValue
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import androidx.wear.compose.material3.rememberRevealState
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.music.LeaderboardItem
import cn.guoyujie666.music.compose.core.music.SongListItem
import cn.guoyujie666.music.compose.wear.CaptureAwareScrollIndicator
import cn.guoyujie666.music.compose.wear.WearSwipeToReveal
import cn.guoyujie666.music.compose.wear.WearDialog
import cn.guoyujie666.music.compose.wear.R
import cn.guoyujie666.music.compose.wear.WearTrackCover
import cn.guoyujie666.music.compose.wear.WearTrackRow
import cn.guoyujie666.music.compose.wear.WearQualityBadge
import cn.guoyujie666.music.compose.wear.WearSourceSubtitle
import cn.guoyujie666.music.compose.wear.aggregateSearchSourceBadge
import cn.guoyujie666.music.compose.wear.onlineSearchQualityBadge
import cn.guoyujie666.music.compose.wear.library.WearTextInputDialog
import cn.guoyujie666.music.compose.wear.library.toWearTrack
import cn.guoyujie666.music.compose.wear.wearSourceName
import kotlinx.coroutines.launch

@Composable
internal fun WearDiscoverHomeScreen(
    activeUserApiName: String?,
    onOpenSearch: () -> Unit,
    onOpenPlaza: () -> Unit,
    onOpenLeaderboards: () -> Unit,
    onOpenUserApi: () -> Unit,
) {
    val state = rememberTransformingLazyColumnState()
    val spec = rememberTransformationSpec()

    ScreenScaffold(
        modifier = Modifier.testTag("wear-discover-home"),
        scrollState = state,
        scrollIndicator = { CaptureAwareScrollIndicator(state) },
    ) { padding ->
        TransformingLazyColumn(
            state = state,
            contentPadding = padding,
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            item {
                ListHeader(
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ListHeaderDefaults.minimumTopListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                ) { Text(stringResource(R.string.discover_title)) }
            }
            item {
                FilledTonalButton(
                    onClick = onOpenSearch,
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    icon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    label = { Text(stringResource(R.string.discover_search), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
            item {
                FilledTonalButton(
                    onClick = onOpenPlaza,
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    icon = { Icon(Icons.Rounded.Album, contentDescription = null) },
                    label = { Text(stringResource(R.string.discover_plaza), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
            item {
                FilledTonalButton(
                    onClick = onOpenLeaderboards,
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    icon = { Icon(Icons.Rounded.Leaderboard, contentDescription = null) },
                    label = { Text(stringResource(R.string.discover_leaderboards), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
            item {
                FilledTonalButton(
                    onClick = onOpenUserApi,
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    icon = { Icon(Icons.Rounded.Extension, contentDescription = null) },
                    label = { Text(stringResource(R.string.discover_user_api), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text(
                            activeUserApiName ?: stringResource(R.string.user_api_empty),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }
        }
    }
}

@Composable
internal fun WearSearchScreen(
    uiState: WearSearchUiState,
    currentMediaId: String?,
    isPlaying: Boolean,
    onSearch: (String) -> Unit,
    onClearSearch: () -> Unit,
    fetchSuggestions: suspend (String, String) -> List<String>,
    onLoadMore: () -> Unit,
    onSwitchTab: (WearSearchTab) -> Unit,
    onCycleSource: () -> Unit,
    onClearHistory: () -> Unit,
    onPlaySong: (List<MusicInfo>, Int) -> Unit,
    onPlayNext: (MusicInfo) -> Unit,
    onOpenSongDetail: (MusicInfo) -> Unit,
    onOpenSongList: (SongListItem) -> Unit,
) {
    val state = rememberTransformingLazyColumnState()
    val spec = rememberTransformationSpec()
    val scope = rememberCoroutineScope()
    var showInputDialog by remember { mutableStateOf(false) }

    ScreenScaffold(
        modifier = Modifier.testTag("wear-search"),
        scrollState = state,
        scrollIndicator = { CaptureAwareScrollIndicator(state) },
    ) { padding ->
        TransformingLazyColumn(
            state = state,
            contentPadding = padding,
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            item {
                ListHeader(
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ListHeaderDefaults.minimumTopListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                ) { Text(stringResource(R.string.search_title)) }
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilledTonalButton(
                        onClick = { showInputDialog = true },
                        modifier = Modifier.weight(1f),
                        transformation = SurfaceTransformation(spec),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.primary,
                            iconColor = MaterialTheme.colorScheme.primary,
                        ),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        icon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        label = {
                            Text(
                                uiState.query.ifBlank { stringResource(R.string.search_hint) },
                                modifier = Modifier.basicMarquee(),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                    if (uiState.query.isNotBlank()) {
                        FilledTonalIconButton(onClick = onClearSearch, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.search_clear_query))
                        }
                    }
                }
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val nextTab = if (uiState.tab == WearSearchTab.Songs) WearSearchTab.SongLists else WearSearchTab.Songs
                    FilledTonalButton(
                        onClick = { onSwitchTab(nextTab) },
                        modifier = Modifier.weight(1f),
                        transformation = SurfaceTransformation(spec),
                        label = {
                            Text(
                                stringResource(
                                    if (uiState.tab == WearSearchTab.Songs) R.string.search_tab_songs else R.string.search_tab_lists,
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                    FilledTonalButton(
                        onClick = onCycleSource,
                        modifier = Modifier.weight(1f),
                        transformation = SurfaceTransformation(spec),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        label = {
                            Text(
                                wearSourceName(uiState.source),
                                modifier = Modifier.fillMaxWidth().basicMarquee(),
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                            )
                        },
                    )
                }
            }

            if (uiState.needsSodaScript) { item { SodaScriptNotice() } }
            if (uiState.isLoading && uiState.songResults.isEmpty() && uiState.listResults.isEmpty()) {
                item {
                    CircularProgressIndicator(modifier = Modifier.padding(vertical = 12.dp).size(24.dp))
                }
            } else if (!uiState.searched) {
                if (uiState.history.isNotEmpty()) {
                    item {
                        ListSubHeader(
                            modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
                            transformation = SurfaceTransformation(spec),
                        ) { Text(stringResource(R.string.search_history)) }
                    }
                    items(uiState.history.take(5), key = { "hist_$it" }) { keyword ->
                        FilledTonalButton(
                            onClick = { onSearch(keyword) },
                            modifier = Modifier.fillMaxWidth()
                                .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                                .transformedHeight(this, spec),
                            transformation = SurfaceTransformation(spec),
                            icon = { Icon(Icons.Rounded.History, contentDescription = null) },
                            label = { Text(keyword, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        )
                    }
                    item {
                        FilledTonalButton(
                            onClick = onClearHistory,
                            modifier = Modifier.fillMaxWidth()
                                .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                                .transformedHeight(this, spec),
                            transformation = SurfaceTransformation(spec),
                            icon = { Icon(Icons.Rounded.DeleteSweep, contentDescription = null) },
                            label = { Text(stringResource(R.string.search_clear_history), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        )
                    }
                }
                if (uiState.hotKeywords.isNotEmpty()) {
                    item {
                        ListSubHeader(
                            modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
                            transformation = SurfaceTransformation(spec),
                        ) { Text(stringResource(R.string.search_hot)) }
                    }
                    items(uiState.hotKeywords.take(8), key = { "hot_$it" }) { keyword ->
                        FilledTonalButton(
                            onClick = { onSearch(keyword) },
                            modifier = Modifier.fillMaxWidth()
                                .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                                .transformedHeight(this, spec),
                            transformation = SurfaceTransformation(spec),
                            icon = { Icon(Icons.Rounded.LocalFireDepartment, contentDescription = null) },
                            label = { Text(keyword, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        )
                    }
                }
            } else if (uiState.tab == WearSearchTab.Songs) {
                if (uiState.songResults.isEmpty()) {
                    item {
                        Text(
                            stringResource(R.string.search_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                        )
                    }
                } else {
                    itemsIndexed(uiState.songResults, key = { idx, s -> "${s.source}_${s.id}_$idx" }) { index, song ->
                        OnlineTrackSwipeRow(
                            song = song,
                            qualityBadge = song.onlineSearchQualityBadge(),
                            sourceBadge = aggregateSearchSourceBadge(uiState.source, song.source),
                            isCurrent = currentMediaId != null && currentMediaId == song.id,
                            isPlaying = isPlaying,
                            transformation = SurfaceTransformation(spec),
                            onPlay = { onPlaySong(uiState.songResults, index) },
                            onPlayNext = { onPlayNext(song) },
                            onOpenDetail = { onOpenSongDetail(song) },
                            scope = scope,
                            modifier = Modifier
                                .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                                .transformedHeight(this, spec),
                        )
                    }
                    if (uiState.hasMore) {
                        item {
                            FilledTonalButton(
                                onClick = onLoadMore,
                                enabled = !uiState.isLoading,
                                modifier = Modifier.fillMaxWidth()
                                    .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                                    .transformedHeight(this, spec),
                                transformation = SurfaceTransformation(spec),
                                label = {
                                    Text(
                                        stringResource(if (uiState.isLoading) R.string.loading else R.string.load_more),
                                        maxLines = 1,
                                    )
                                },
                            )
                        }
                    }
                }
            } else {
                if (uiState.listResults.isEmpty()) {
                    item {
                        Text(
                            stringResource(R.string.search_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                        )
                    }
                } else {
                    items(uiState.listResults, key = { "${it.source}_${it.id}" }) { item ->
                        SongListCardRow(
                            item = item,
                            sourceBadge = aggregateSearchSourceBadge(uiState.source, item.source),
                            onClick = { onOpenSongList(item) },
                            transformation = SurfaceTransformation(spec),
                            modifier = Modifier
                                .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                                .transformedHeight(this, spec),
                        )
                    }
                    if (uiState.hasMore) {
                        item {
                            FilledTonalButton(
                                onClick = onLoadMore,
                                enabled = !uiState.isLoading,
                                modifier = Modifier.fillMaxWidth()
                                    .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                                    .transformedHeight(this, spec),
                                transformation = SurfaceTransformation(spec),
                                label = { Text(stringResource(R.string.load_more), maxLines = 1) },
                            )
                        }
                    }
                }
            }
        }
    }

    WearSearchInputDialog(
        visible = showInputDialog,
        uiState = uiState,
        fetchSuggestions = fetchSuggestions,
        onDismiss = { showInputDialog = false },
        onSearch = { keyword ->
            showInputDialog = false
            onSearch(keyword)
        },
    )
}

@Composable
internal fun WearSongListPlazaScreen(
    uiState: WearPlazaUiState,
    onCycleSource: () -> Unit,
    onToggleSort: () -> Unit,
    onSelectTag: (String, String) -> Unit,
    onOpenByIdOrUrl: (String) -> Unit,
    onOpenSongList: (SongListItem) -> Unit,
    onLoadMore: () -> Unit,
) {
    val state = rememberTransformingLazyColumnState()
    val spec = rememberTransformationSpec()
    var showTagDialog by remember { mutableStateOf(false) }
    var showOpenIdDialog by remember { mutableStateOf(false) }

    ScreenScaffold(
        modifier = Modifier.testTag("wear-plaza"),
        scrollState = state,
        scrollIndicator = { CaptureAwareScrollIndicator(state) },
    ) { padding ->
        TransformingLazyColumn(
            state = state,
            contentPadding = padding,
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            item {
                ListHeader(
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ListHeaderDefaults.minimumTopListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                ) { Text(stringResource(R.string.plaza_title)) }
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilledTonalButton(
                        onClick = onCycleSource,
                        modifier = Modifier.weight(1f),
                        transformation = SurfaceTransformation(spec),
                        icon = { Icon(Icons.Rounded.Public, contentDescription = null) },
                        label = {
                            Text(
                                wearSourceName(uiState.source),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                    FilledTonalIconButton(
                        onClick = { showOpenIdDialog = true },
                        modifier = Modifier.size(46.dp),
                    ) {
                        Icon(Icons.Rounded.Link, contentDescription = stringResource(R.string.plaza_open_id))
                    }
                }
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilledTonalButton(
                        onClick = onToggleSort,
                        modifier = Modifier.weight(1f),
                        transformation = SurfaceTransformation(spec),
                        label = {
                            Text(
                                stringResource(
                                    if (uiState.sortId == "hot") R.string.plaza_sort_hot else R.string.plaza_sort_new,
                                ),
                                maxLines = 1,
                            )
                        },
                    )
                    FilledTonalButton(
                        onClick = { showTagDialog = true },
                        modifier = Modifier.weight(1f),
                        transformation = SurfaceTransformation(spec),
                        icon = { Icon(Icons.Rounded.Tag, contentDescription = null) },
                        label = {
                            Text(
                                uiState.selectedTagName.ifBlank { stringResource(R.string.plaza_tag_all) },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                }
            }
            if (uiState.needsSodaScript) { item { SodaScriptNotice() } }
            if (uiState.isLoading && uiState.items.isEmpty()) {
                item { CircularProgressIndicator(modifier = Modifier.padding(vertical = 12.dp).size(24.dp)) }
            } else if (uiState.items.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.plaza_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    )
                }
            } else {
                items(uiState.items, key = { "${it.source}_${it.id}" }) { item ->
                    SongListCardRow(
                        item = item,
                        onClick = { onOpenSongList(item) },
                        transformation = SurfaceTransformation(spec),
                        modifier = Modifier
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                            .transformedHeight(this, spec),
                    )
                }
                if (uiState.hasMore) {
                    item {
                        FilledTonalButton(
                            onClick = onLoadMore,
                            enabled = !uiState.isLoading,
                            modifier = Modifier.fillMaxWidth()
                                .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                                .transformedHeight(this, spec),
                            transformation = SurfaceTransformation(spec),
                            label = { Text(stringResource(R.string.load_more), maxLines = 1) },
                        )
                    }
                }
            }
        }
    }

    WearDialog(visible = showTagDialog, onDismissRequest = { showTagDialog = false }) {
        AlertDialogContent(
            title = { Text(stringResource(R.string.plaza_tag_all), textAlign = TextAlign.Center) },
        ) {
            item {
                FilledTonalButton(
                    onClick = {
                        showTagDialog = false
                        onSelectTag("", "")
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.plaza_tag_all), maxLines = 1) },
                )
            }
            val flatTags = uiState.tags.flatMap { group ->
                if (group.children.isEmpty()) listOf(group) else group.children
            }.take(24)
            items(flatTags, key = { "${it.id}_${it.name}" }) { tag ->
                FilledTonalButton(
                    onClick = {
                        showTagDialog = false
                        onSelectTag(tag.id, tag.name)
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(tag.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
        }
    }

    WearTextInputDialog(
        visible = showOpenIdDialog,
        title = stringResource(R.string.plaza_open_id),
        placeholder = stringResource(R.string.plaza_open_id_hint),
        onDismiss = { showOpenIdDialog = false },
        onConfirm = { raw ->
            showOpenIdDialog = false
            onOpenByIdOrUrl(raw)
        },
    )
}

@Composable
internal fun WearOnlinePlaylistScreen(
    uiState: WearOnlinePlaylistUiState,
    currentMediaId: String?,
    isPlaying: Boolean,
    onPlaySongs: (List<MusicInfo>, Int) -> Unit,
    onPlayNext: (MusicInfo) -> Unit,
    onOpenSongDetail: (MusicInfo) -> Unit,
    onPlayAll: (List<MusicInfo>, Int) -> Unit,
    onToggleCollect: () -> Unit,
    onSyncCollected: () -> Unit,
    onLoadMore: () -> Unit,
    onDownloadAll: (() -> Unit)? = null,
) {
    val state = rememberTransformingLazyColumnState()
    val spec = rememberTransformationSpec()
    val scope = rememberCoroutineScope()

    ScreenScaffold(
        modifier = Modifier.testTag("wear-online-playlist"),
        scrollState = state,
        scrollIndicator = { CaptureAwareScrollIndicator(state) },
    ) { padding ->
        TransformingLazyColumn(
            state = state,
            contentPadding = padding,
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            item {
                ListHeader(
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ListHeaderDefaults.minimumTopListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            uiState.info.name.ifBlank { uiState.listId },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            wearSourceName(uiState.source),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilledTonalButton(
                        onClick = { if (uiState.songs.isNotEmpty()) onPlayAll(uiState.songs, 0) },
                        enabled = uiState.songs.isNotEmpty(),
                        modifier = Modifier.weight(1f),
                        transformation = SurfaceTransformation(spec),
                        icon = { Icon(Icons.Rounded.PlayArrow, contentDescription = null) },
                        label = {
                            Text(
                                pluralStringResource(R.plurals.queue_count, uiState.songs.size, uiState.songs.size),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                    FilledTonalIconButton(
                        onClick = onToggleCollect,
                        modifier = Modifier.size(46.dp),
                    ) {
                        Icon(
                            imageVector = if (uiState.isCollected) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            contentDescription = stringResource(
                                if (uiState.isCollected) R.string.plaza_collected else R.string.plaza_collect,
                            ),
                        )
                    }
                    if (uiState.isCollected) {
                        FilledTonalIconButton(
                            onClick = onSyncCollected,
                            modifier = Modifier.size(46.dp),
                        ) {
                            Icon(Icons.Rounded.Sync, contentDescription = stringResource(R.string.plaza_sync))
                        }
                    }
                }
            }
            if (uiState.needsSodaScript) { item { SodaScriptNotice() } }
            if (uiState.isLoading && uiState.songs.isEmpty()) {
                item { CircularProgressIndicator(modifier = Modifier.padding(vertical = 12.dp).size(24.dp)) }
            } else {
                itemsIndexed(uiState.songs, key = { idx, s -> "${s.id}_$idx" }) { index, song ->
                    OnlineTrackSwipeRow(
                        song = song,
                        isCurrent = currentMediaId != null && currentMediaId == song.id,
                        isPlaying = isPlaying,
                        transformation = SurfaceTransformation(spec),
                        onPlay = { onPlaySongs(uiState.songs, index) },
                        onPlayNext = { onPlayNext(song) },
                        onOpenDetail = { onOpenSongDetail(song) },
                        scope = scope,
                        modifier = Modifier
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                            .transformedHeight(this, spec),
                    )
                }
                if (onDownloadAll != null && uiState.songs.isNotEmpty()) {
                    item {
                        FilledTonalButton(
                            onClick = onDownloadAll,
                            modifier = Modifier.fillMaxWidth()
                                .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                                .transformedHeight(this, spec),
                            transformation = SurfaceTransformation(spec),
                            icon = { Icon(Icons.Rounded.Download, contentDescription = null) },
                            label = { Text(stringResource(R.string.download_all), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        )
                    }
                }
                if (uiState.hasMore) {
                    item {
                        FilledTonalButton(
                            onClick = onLoadMore,
                            enabled = !uiState.isLoading,
                            modifier = Modifier.fillMaxWidth()
                                .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                                .transformedHeight(this, spec),
                            transformation = SurfaceTransformation(spec),
                            label = { Text(stringResource(R.string.load_more), maxLines = 1) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun WearLeaderboardScreen(
    uiState: WearLeaderboardUiState,
    onCycleSource: () -> Unit,
    onOpenBoard: (LeaderboardItem) -> Unit,
) {
    val state = rememberTransformingLazyColumnState()
    val spec = rememberTransformationSpec()

    ScreenScaffold(
        modifier = Modifier.testTag("wear-leaderboard"),
        scrollState = state,
        scrollIndicator = { CaptureAwareScrollIndicator(state) },
    ) { padding ->
        TransformingLazyColumn(
            state = state,
            contentPadding = padding,
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            item {
                ListHeader(
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ListHeaderDefaults.minimumTopListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                ) { Text(stringResource(R.string.leaderboard_title)) }
            }
            item {
                FilledTonalButton(
                    onClick = onCycleSource,
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    icon = { Icon(Icons.Rounded.Public, contentDescription = null) },
                    label = { Text(wearSourceName(uiState.source), maxLines = 2, overflow = TextOverflow.Ellipsis) },
                )
            }
            if (uiState.needsSodaScript) { item { SodaScriptNotice() } }
            if (uiState.isLoadingBoards) {
                item { CircularProgressIndicator(modifier = Modifier.padding(vertical = 12.dp).size(24.dp)) }
            } else if (uiState.boards.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.leaderboard_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    )
                }
            } else {
                items(uiState.boards, key = { "${uiState.source}_${it.id}" }) { board ->
                    FilledTonalButton(
                        onClick = { onOpenBoard(board) },
                        modifier = Modifier.fillMaxWidth()
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                            .transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                        contentPadding = if (!board.pic.isNullOrBlank()) {
                            PaddingValues(start = 8.dp, top = 6.dp, end = 14.dp, bottom = 6.dp)
                        } else ButtonDefaults.ContentPadding,
                        icon = {
                            if (!board.pic.isNullOrBlank()) {
                                WearTrackCover(artworkUri = board.pic, size = 34.dp)
                            } else {
                                Icon(Icons.Rounded.Leaderboard, contentDescription = null)
                            }
                        },
                        label = { Text(board.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                }
            }
        }
    }
}

@Composable
internal fun WearLeaderboardDetailScreen(
    uiState: WearLeaderboardUiState,
    currentMediaId: String?,
    isPlaying: Boolean,
    onPlaySongs: (List<MusicInfo>, Int) -> Unit,
    onPlayNext: (MusicInfo) -> Unit,
    onOpenSongDetail: (MusicInfo) -> Unit,
    onLoadMore: () -> Unit,
) {
    val state = rememberTransformingLazyColumnState()
    val spec = rememberTransformationSpec()
    val scope = rememberCoroutineScope()

    ScreenScaffold(
        modifier = Modifier.testTag("wear-leaderboard-detail"),
        scrollState = state,
        scrollIndicator = { CaptureAwareScrollIndicator(state) },
    ) { padding ->
        TransformingLazyColumn(
            state = state,
            contentPadding = padding,
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            item {
                ListHeader(
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ListHeaderDefaults.minimumTopListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                ) {
                    Text(
                        uiState.selectedBoard?.name ?: stringResource(R.string.leaderboard_title),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (uiState.needsSodaScript) { item { SodaScriptNotice() } }
            if (uiState.isLoadingSongs && uiState.songs.isEmpty()) {
                item { CircularProgressIndicator(modifier = Modifier.padding(vertical = 12.dp).size(24.dp)) }
            } else {
                itemsIndexed(uiState.songs, key = { idx, s -> "${s.id}_$idx" }) { index, song ->
                    OnlineTrackSwipeRow(
                        song = song,
                        isCurrent = currentMediaId != null && currentMediaId == song.id,
                        isPlaying = isPlaying,
                        transformation = SurfaceTransformation(spec),
                        onPlay = { onPlaySongs(uiState.songs, index) },
                        onPlayNext = { onPlayNext(song) },
                        onOpenDetail = { onOpenSongDetail(song) },
                        scope = scope,
                        modifier = Modifier
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                            .transformedHeight(this, spec),
                    )
                }
                if (uiState.hasMore) {
                    item {
                        FilledTonalButton(
                            onClick = onLoadMore,
                            enabled = !uiState.isLoadingSongs,
                            modifier = Modifier.fillMaxWidth()
                                .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                                .transformedHeight(this, spec),
                            transformation = SurfaceTransformation(spec),
                            label = { Text(stringResource(R.string.load_more), maxLines = 1) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SongListCardRow(
    item: SongListItem,
    onClick: () -> Unit,
    transformation: SurfaceTransformation,
    modifier: Modifier = Modifier,
    sourceBadge: String? = null,
) {
    val sub = buildList {
        if (item.author.isNotBlank()) add(item.author)
        val countStr = formatPlayCount(item.playCount)
        if (countStr.isNotEmpty()) add(countStr)
    }.joinToString(" · ")
    FilledTonalButton(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        transformation = transformation,
        contentPadding = PaddingValues(start = 8.dp, top = 6.dp, end = 14.dp, bottom = 6.dp),
        icon = { WearTrackCover(artworkUri = item.pic, size = 36.dp) },
        label = { Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        secondaryLabel = when {
            sourceBadge != null -> ({ WearSourceSubtitle(sourceBadge, sub) })
            sub.isNotBlank() -> ({ Text(sub, maxLines = 1, overflow = TextOverflow.Ellipsis) })
            else -> null
        },
    )
}

@Composable
private fun OnlineTrackSwipeRow(
    song: MusicInfo,
    isCurrent: Boolean,
    isPlaying: Boolean,
    transformation: SurfaceTransformation,
    onPlay: () -> Unit,
    onPlayNext: () -> Unit,
    onOpenDetail: () -> Unit,
    scope: kotlinx.coroutines.CoroutineScope,
    modifier: Modifier = Modifier,
    qualityBadge: WearQualityBadge? = null,
    sourceBadge: String? = null,
) {
    val revealState = rememberRevealState()
    val triggerPlayNext: () -> Unit = {
        onPlayNext()
        scope.launch { revealState.animateTo(RevealValue.Covered) }
    }
    val triggerDetail: () -> Unit = {
        onOpenDetail()
        scope.launch { revealState.animateTo(RevealValue.Covered) }
    }
    WearSwipeToReveal(
        primaryAction = {
            PrimaryActionButton(
                onClick = triggerPlayNext,
                icon = {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                        contentDescription = stringResource(R.string.play_next),
                    )
                },
                text = { Text(stringResource(R.string.play_next), maxLines = 1) },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            )
        },
        secondaryAction = {
            SecondaryActionButton(
                onClick = triggerDetail,
                icon = {
                    Icon(
                        imageVector = Icons.Rounded.Info,
                        contentDescription = stringResource(R.string.song_detail_title),
                    )
                },
            )
        },
        onSwipePrimaryAction = triggerPlayNext,
        revealState = revealState,
        modifier = modifier.fillMaxWidth(),
    ) {
        WearTrackRow(
            track = song.toWearTrack(),
            qualityBadge = qualityBadge,
            sourceBadge = sourceBadge,
            onClick = onPlay,
            isCurrent = isCurrent,
            isPlaying = isCurrent && isPlaying,
            transformation = transformation,
        )
    }
}


@Composable
private fun SodaScriptNotice() {
    Text(
        stringResource(R.string.sd_requires_source),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
    )
}
