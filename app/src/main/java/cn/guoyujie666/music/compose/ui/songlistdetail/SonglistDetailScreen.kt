@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package cn.guoyujie666.music.compose.ui.songlistdetail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.ui.common.AddToPlaylistDialog
import cn.guoyujie666.music.compose.ui.common.AppBarBackButton
import cn.guoyujie666.music.compose.ui.common.AppLoadingIndicator
import cn.guoyujie666.music.compose.ui.common.ExpressivePullToRefreshBox
import cn.guoyujie666.music.compose.ui.common.OnlineSongRow
import cn.guoyujie666.music.compose.ui.common.PlaylistArtwork
import cn.guoyujie666.music.compose.ui.common.appBarSurfaceColors
import cn.guoyujie666.music.compose.ui.common.playlistPlayCount
import cn.guoyujie666.music.compose.ui.home.viewmodel.PlayerViewModel
import cn.guoyujie666.music.compose.ui.home.viewmodel.SettingsViewModel
import cn.guoyujie666.music.compose.ui.home.viewmodel.UserListViewModel
import cn.guoyujie666.music.compose.ui.i18n.t
import kotlinx.coroutines.flow.first

@Composable
fun SonglistDetailScreen(
    listId: String,
    source: String = "",
    onBack: () -> Unit = {},
    modifier: Modifier = Modifier,
    viewModel: SonglistDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val player: PlayerViewModel = hiltViewModel()
    val library: UserListViewModel = hiltViewModel()
    val settingsViewModel: SettingsViewModel = hiltViewModel()
    val settings by settingsViewModel.settings.collectAsStateWithLifecycle()
    val current by player.currentMusicInfo.collectAsStateWithLifecycle()
    val userLists by library.userLists.collectAsStateWithLifecycle()
    var pendingSong by remember(listId, source) { mutableStateOf<MusicInfo?>(null) }
    var removeCollectionId by rememberSaveable(listId, source) { mutableStateOf<String?>(null) }
    val collectionId = state.listId.collectionKey(state.source)
    val collection = userLists.firstOrNull {
        collectionId.isNotBlank() && it.source.orEmpty() == state.source &&
            it.sourceListId?.collectionKey(state.source) == collectionId
    }
    val title = t("playlist_detail")
    val playlistName = state.name.ifBlank { t("songlist") }
    val playbackId = "songlist:${state.source}:${state.listId}"
    LaunchedEffect(listId, source) { viewModel.load(listId, source) }

    Surface(modifier = modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxSize()) {
            TopAppBar(
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { AppBarBackButton(onBack) },
                colors = appBarSurfaceColors(),
            )
            Box(
                Modifier.weight(1f).fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
                contentAlignment = Alignment.TopCenter,
            ) {
                key(listId, source) {
                    SongListDetailContent(
                        state = state,
                        current = current?.musicInfo,
                        showAlbum = settings.listIsShowAlbumName,
                        showDuration = settings.listIsShowInterval,
                        useAlias = settings.sourceNameType == "alias",
                        collected = collection != null,
                        onPlayAll = { player.playList(playbackId, state.songs, 0) },
                        onCollect = {
                            if (collection != null) {
                                removeCollectionId = collection.id
                            } else {
                                val list = library.createList(
                                    name = playlistName,
                                    source = state.source.ifBlank { null },
                                    sourceListId = state.listId,
                                )
                                library.setSongs(list.id, state.songs.distinctBy(MusicInfo::id))
                            }
                        },
                        onPlay = { index -> player.playInList(playbackId, state.songs, index) },
                        onPlayLater = { player.addToTempPlayList(it) },
                        onAdd = { pendingSong = it },
                        onRefresh = viewModel::refresh,
                        onLoadMore = viewModel::loadMore,
                        onRetry = viewModel::retry,
                        modifier = Modifier.widthIn(max = 820.dp).fillMaxSize(),
                    )
                }
            }
        }
    }

    removeCollectionId?.let { id ->
        val saved = userLists.firstOrNull { it.id == id }
        if (saved != null) {
            AlertDialog(
                onDismissRequest = { removeCollectionId = null },
                title = { Text(t("playlist_uncollect")) },
                text = { Text(t("playlist_uncollect_message", "name" to saved.name)) },
                confirmButton = {
                    Button(onClick = { library.deleteList(id); removeCollectionId = null }) { Text(t("confirm")) }
                },
                dismissButton = { TextButton(onClick = { removeCollectionId = null }) { Text(t("cancel")) } },
            )
        }
    }
    pendingSong?.let { song ->
        AddToPlaylistDialog(
            song = song,
            userLists = userLists,
            songCounts = mapOf("default" to player.getDefaultList().size, "love" to library.getSongCount("love")) +
                userLists.associate { it.id to library.getSongCount(it.id) },
            onDismiss = { pendingSong = null },
            onAddToList = { id ->
                if (id == "default") player.addToTempPlayList(song) else library.addSong(id, song)
                pendingSong = null
            },
            onCreateList = { name -> library.createList(name) },
        )
    }
}

private fun String.collectionKey(source: String): String {
    val id = parseSongListId(this)
    return if (source == "kw") id.removePrefix("digest-8__") else id
}

@Composable
private fun SongListDetailContent(
    state: SongListDetailUiState,
    current: MusicInfo?,
    showAlbum: Boolean,
    showDuration: Boolean,
    useAlias: Boolean,
    collected: Boolean,
    onPlayAll: () -> Unit,
    onCollect: () -> Unit,
    onPlay: (Int) -> Unit,
    onPlayLater: (MusicInfo) -> Unit,
    onAdd: (MusicInfo) -> Unit,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    LaunchedEffect(state.songs.size, state.canLoadMore, state.isLoading, state.isRefreshing, state.error) {
        if (state.songs.isNotEmpty() && state.canLoadMore && !state.isLoading && !state.isRefreshing && state.error == null) {
            snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull { it.key is Int }?.key as? Int }
                .first { it != null && it >= state.songs.size - 5 }
            onLoadMore()
        }
    }
    val bottomInset = WindowInsets.safeDrawing.asPaddingValues().calculateBottomPadding()
    ExpressivePullToRefreshBox(state.isRefreshing, onRefresh, modifier) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottomInset + 16.dp),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
        ) {
            val showHeader = state.name.isNotBlank() || state.songs.isNotEmpty() ||
                (state.listId.isNotBlank() && !state.isLoading && !state.isRefreshing && state.error == null)
            if (showHeader) {
                item(key = "playlist-header") {
                    PlaylistHeader(state, useAlias, collected, onPlayAll, onCollect)
                }
                item(key = "tracks-heading") {
                    Text(
                        t("songs_count", "n" to maxOf(state.songs.size, state.total).toString()),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp, top = 12.dp, bottom = 6.dp).semantics { heading() },
                    )
                }
            }
            itemsIndexed(state.songs, key = { index, _ -> index }) { index, song ->
                OnlineSongRow(
                    song = song,
                    index = index,
                    count = state.songs.size,
                    current = current?.id == song.id && current.source == song.source,
                    showAlbum = showAlbum,
                    showDuration = showDuration,
                    onPlay = { onPlay(index) },
                    onPlayLater = { onPlayLater(song) },
                    onAdd = { onAdd(song) },
                    leading = {
                        Box(Modifier.widthIn(min = 32.dp), contentAlignment = Alignment.Center) {
                            Text("${index + 1}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    },
                )
            }
            if (state.songs.isEmpty() || state.error != null || (state.isLoading && !state.isRefreshing)) {
                item(key = "playlist-status") {
                    val initial = !showHeader && state.songs.isEmpty()
                    val statusModifier = if (initial) Modifier.fillParentMaxSize() else Modifier.fillMaxWidth().padding(20.dp)
                    Box(statusModifier, contentAlignment = Alignment.Center) {
                        when {
                            state.isRefreshing -> Unit
                            state.isLoading || (state.listId.isBlank() && state.error == null) -> AppLoadingIndicator()
                            state.error != null -> Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(t("load_failed"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                FilledTonalButton(onClick = onRetry) { Text(t("retry")) }
                            }
                            else -> Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.AutoMirrored.Rounded.QueueMusic, null, tint = MaterialTheme.colorScheme.primary)
                                Text(t("no_songs"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaylistHeader(
    state: SongListDetailUiState,
    useAlias: Boolean,
    collected: Boolean,
    onPlayAll: () -> Unit,
    onCollect: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var expanded by rememberSaveable(state.listId, state.source) { mutableStateOf(false) }
    var descriptionOverflows by remember(state.desc) { mutableStateOf(false) }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = colors.primaryContainer,
        contentColor = colors.onPrimaryContainer,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                PlaylistArtwork(state.pic, Modifier.size(88.dp).clip(MaterialTheme.shapes.large))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        state.name.ifBlank { t("songlist") },
                        modifier = Modifier.semantics { heading() },
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (state.author.isNotBlank()) {
                        Text(state.author, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    val platform = state.source.takeIf { it.isNotBlank() }?.let { t(if (useAlias) "source_alias_$it" else "src_$it") }
                    val plays = state.playCount.takeIf { it > 0 }?.let { t("play_count", "n" to playlistPlayCount(it)) }
                    val metadata = listOfNotNull(platform, plays).joinToString(" · ")
                    if (metadata.isNotEmpty()) Text(metadata, style = MaterialTheme.typography.labelMedium)
                }
            }
            if (state.desc.isNotBlank()) {
                Column {
                    Text(
                        state.desc,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = if (expanded) Int.MAX_VALUE else 3,
                        overflow = TextOverflow.Ellipsis,
                        onTextLayout = { if (!expanded) descriptionOverflows = it.hasVisualOverflow },
                    )
                    if (expanded || descriptionOverflows) {
                        TextButton(onClick = { expanded = !expanded }) {
                            Text(t(if (expanded) "playlist_show_less" else "playlist_show_more"))
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onPlayAll,
                    enabled = state.songs.isNotEmpty(),
                    modifier = Modifier.weight(1f),
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Icon(Icons.Rounded.PlayArrow, null, Modifier.size(20.dp))
                    Text(t("play_all"), modifier = Modifier.padding(start = 6.dp))
                }
                FilledTonalIconToggleButton(
                    checked = collected,
                    onCheckedChange = { onCollect() },
                    enabled = collected || state.songs.isNotEmpty() || state.name.isNotBlank(),
                ) {
                    Icon(
                        if (collected) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        t(if (collected) "playlist_uncollect" else "collect"),
                    )
                }
            }
        }
    }
}
