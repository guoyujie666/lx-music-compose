package cn.guoyujie666.music.compose.wear

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.FilledTonalIconButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ListHeaderDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import cn.guoyujie666.music.compose.wear.library.WearConfirmDialog
import cn.guoyujie666.music.compose.wear.library.WearTextInputDialog
import kotlinx.coroutines.flow.first

@Composable
internal fun PlaybackQueueScreen(
    playback: WearPlaybackState,
    onAction: ((WearPlaybackAction) -> Unit)?,
    onOpenLibrary: (() -> Unit)? = null,
    initialRevealedIndex: Int? = null,
    remotePreview: Boolean = false,
    onTrackSelected: (() -> Unit)? = null,
) {
    @Suppress("UNUSED_VARIABLE")
    val ignoredInitialReveal = initialRevealedIndex
    val listState = rememberTransformingLazyColumnState()
    val transformationSpec = rememberTransformationSpec()
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var showSearchDialog by remember { mutableStateOf(false) }
    var pendingRemove by remember { mutableStateOf<Pair<Int, WearTrack>?>(null) }

    if (playback.queue.isEmpty()) {
        if (!remotePreview && !playback.isReady) {
            ScreenScaffold { padding ->
                Box(
                    modifier = Modifier.fillMaxSize().padding(padding),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(28.dp),
                        strokeWidth = 2.5.dp,
                    )
                }
            }
            return
        }
        ScreenScaffold { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(start = 24.dp, end = 24.dp, bottom = if (onOpenLibrary != null) 48.dp else 0.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
            ) {
                Icon(
                    painterResource(R.drawable.ic_queue),
                    contentDescription = null,
                    modifier = Modifier.size(28.dp),
                    tint = MaterialTheme.colorScheme.primaryDim,
                )
                Text(
                    stringResource(R.string.queue_empty),
                    style = MaterialTheme.typography.titleSmall,
                    textAlign = TextAlign.Center,
                )
                Text(
                    stringResource(if (remotePreview) R.string.phone_queue_preview else R.string.choose_local_music),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            if (onOpenLibrary != null) {
                WearEdgeButton(
                    onClick = onOpenLibrary,
                    modifier = Modifier.align(Alignment.BottomCenter),
                ) {
                    Text(stringResource(R.string.local_music), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        return
    }

    val normalizedQuery = searchQuery.trim()
    val filteredQueue = remember(playback.queue, normalizedQuery) {
        if (normalizedQuery.isEmpty()) {
            playback.queue.mapIndexed { idx, track -> IndexedValue(idx, track) }
        } else {
            playback.queue.mapIndexedNotNull { idx, track ->
                if (track.title.contains(normalizedQuery, ignoreCase = true) ||
                    track.artist.contains(normalizedQuery, ignoreCase = true)
                ) {
                    IndexedValue(idx, track)
                } else {
                    null
                }
            }
        }
    }

    val headerCount = if (onOpenLibrary == null) 3 else 4
    LaunchedEffect(playback.currentQueueIndex, playback.currentMediaId, headerCount, normalizedQuery) {
        if (normalizedQuery.isNotEmpty()) return@LaunchedEffect
        val index = playback.currentQueueIndex?.takeIf { it in playback.queue.indices } ?: return@LaunchedEffect
        // Keep top header & search bar comfortably below TimeText when playing early tracks.
        if (index <= 1) return@LaunchedEffect
        val target = headerCount + index
        snapshotFlow { listState.layoutInfo.totalItemsCount }.first { it > target }
        if (listState.isScrollInProgress) return@LaunchedEffect
        val layout = listState.layoutInfo
        val row = layout.visibleItems.firstOrNull { it.index == target }
        if (row == null || row.offset < 0 || row.offset + row.transformedHeight > layout.viewportSize.height) {
            listState.scrollToItem(target)
        }
    }

    ScreenScaffold(
        scrollState = listState,
        scrollIndicator = { CaptureAwareScrollIndicator(listState) },
    ) { padding ->
        TransformingLazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = listState,
            contentPadding = padding,
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            item {
                ListHeader(
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ListHeaderDefaults.minimumTopListContentPadding)
                        .transformedHeight(this, transformationSpec),
                    transformation = SurfaceTransformation(transformationSpec),
                ) {
                    Text(stringResource(if (remotePreview) R.string.phone_queue_preview else R.string.queue_title))
                }
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, transformationSpec),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    FilledTonalButton(
                        onClick = { showSearchDialog = true },
                        modifier = Modifier.weight(1f),
                        transformation = SurfaceTransformation(transformationSpec),
                        icon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        label = {
                            Text(
                                text = normalizedQuery.ifEmpty { stringResource(R.string.queue_search_hint) },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                    if (normalizedQuery.isNotEmpty()) {
                        FilledTonalIconButton(
                            onClick = { searchQuery = "" },
                            modifier = Modifier.size(44.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.queue_search_clear),
                            )
                        }
                    }
                }
            }
            if (onOpenLibrary != null) {
                item {
                    FilledTonalButton(
                        onClick = onOpenLibrary,
                        modifier = Modifier.fillMaxWidth()
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                            .transformedHeight(this, transformationSpec),
                        transformation = SurfaceTransformation(transformationSpec),
                    ) { Text(stringResource(R.string.local_music)) }
                }
            }
            item {
                val countText = if (normalizedQuery.isEmpty()) {
                    pluralStringResource(R.plurals.queue_count, playback.queue.size, playback.queue.size)
                } else {
                    stringResource(R.string.queue_search_result_count, filteredQueue.size, playback.queue.size)
                }
                Text(
                    countText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (filteredQueue.isEmpty() && normalizedQuery.isNotEmpty()) {
                item {
                    Text(
                        text = stringResource(R.string.queue_search_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
            }
            items(filteredQueue, key = { (idx, track) -> "${idx}_${track.mediaId ?: track.title}" }) { (index, track) ->
                val current = index == playback.currentQueueIndex
                val canRemove = onAction != null && playback.queue.size > 1
                WearTrackRow(
                    track = track,
                    onClick = {
                        onAction?.invoke(WearPlaybackAction.PlayQueueItem(index))
                        onTrackSelected?.invoke()
                    },
                    onLongClick = if (canRemove) {
                        { pendingRemove = index to track }
                    } else null,
                    enabled = onAction != null,
                    isCurrent = current,
                    isPlaying = current && playback.isPlaying,
                    transformation = SurfaceTransformation(transformationSpec),
                    modifier = Modifier
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, transformationSpec),
                )
            }
        }
    }

    val removeCandidate = pendingRemove
    WearConfirmDialog(
        visible = removeCandidate != null,
        title = stringResource(R.string.remove_from_queue),
        body = removeCandidate?.second?.title.orEmpty(),
        onDismiss = { pendingRemove = null },
        onConfirm = {
            removeCandidate?.let { (idx, _) ->
                if (idx in playback.queue.indices) {
                    onAction?.invoke(WearPlaybackAction.RemoveQueueItem(idx))
                }
            }
            pendingRemove = null
        },
    )

    WearTextInputDialog(
        visible = showSearchDialog,
        title = stringResource(R.string.queue_search_title),
        placeholder = stringResource(R.string.queue_search_hint),
        initialText = searchQuery,
        allowBlank = true,
        onDismiss = { showSearchDialog = false },
        onConfirm = { input ->
            searchQuery = input.trim()
            showSearchDialog = false
        },
    )
}
