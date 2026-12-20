package cn.guoyujie666.music.compose.wear

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.wear.compose.foundation.lazy.itemsIndexed
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ListHeaderDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.RevealValue
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import androidx.wear.compose.material3.rememberRevealState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@Composable
internal fun PlaybackQueueScreen(
    playback: WearPlaybackState,
    onAction: ((WearPlaybackAction) -> Unit)?,
    onOpenLibrary: (() -> Unit)? = null,
    initialRevealedIndex: Int? = null,
    remotePreview: Boolean = false,
) {
    val listState = rememberTransformingLazyColumnState()
    val transformationSpec = rememberTransformationSpec()
    val scope = rememberCoroutineScope()

    if (playback.queue.isEmpty()) {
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

    val headerCount = if (onOpenLibrary == null) 2 else 3
    LaunchedEffect(playback.currentQueueIndex, playback.currentMediaId, headerCount) {
        val index = playback.currentQueueIndex?.takeIf { it in playback.queue.indices } ?: return@LaunchedEffect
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
            verticalArrangement = Arrangement.spacedBy(4.dp),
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
                Text(
                    pluralStringResource(R.plurals.queue_count, playback.queue.size, playback.queue.size),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            itemsIndexed(playback.queue) { index, track ->
                val current = index == playback.currentQueueIndex
                val canRemove = onAction != null && playback.queue.size > 1
                val rowButton: @Composable () -> Unit = {
                    WearTrackRow(
                        track = track,
                        onClick = { onAction?.invoke(WearPlaybackAction.PlayQueueItem(index)) },
                        enabled = onAction != null,
                        isCurrent = current,
                        isPlaying = current && playback.isPlaying,
                        transformation = SurfaceTransformation(transformationSpec),
                    )
                }

                if (canRemove) {
                    val revealState = rememberRevealState(
                        initialValue = if (index == initialRevealedIndex) RevealValue.RightRevealing else RevealValue.Covered,
                    )
                    val triggerRemove: () -> Unit = {
                        onAction.invoke(WearPlaybackAction.RemoveQueueItem(index))
                        scope.launch { revealState.animateTo(RevealValue.Covered) }
                    }
                    WearSwipeToReveal(
                        primaryAction = {
                            PrimaryActionButton(
                                onClick = triggerRemove,
                                icon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Delete,
                                        contentDescription = stringResource(R.string.remove_from_queue),
                                    )
                                },
                                text = { Text(stringResource(R.string.remove_from_queue), maxLines = 1) },
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        },
                        onSwipePrimaryAction = triggerRemove,
                        revealState = revealState,
                        modifier = Modifier.fillMaxWidth()
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                            .transformedHeight(this, transformationSpec),
                    ) {
                        rowButton()
                    }
                } else {
                    WearTrackRow(
                        track = track,
                        onClick = { onAction?.invoke(WearPlaybackAction.PlayQueueItem(index)) },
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
    }
}
