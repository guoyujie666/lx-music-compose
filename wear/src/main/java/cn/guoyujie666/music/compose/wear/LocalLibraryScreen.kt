package cn.guoyujie666.music.compose.wear

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Shuffle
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
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.EdgeButtonSize
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.FilledTonalIconButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ListHeaderDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.RevealValue
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.SwipeToReveal
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import androidx.wear.compose.material3.rememberRevealState
import kotlinx.coroutines.launch

@Composable
internal fun LocalLibraryScreen(
    library: WearLocalLibraryState,
    canPlay: Boolean,
    currentMediaId: String? = null,
    isPlaying: Boolean = false,
    onRequestAccess: () -> Unit,
    onRefresh: () -> Unit,
    onPlayTracks: (List<WearLocalTrack>, Int, Boolean) -> Unit,
    onPlayNext: (WearLocalTrack) -> Boolean = { false },
    onOpenTrackDetail: ((WearLocalTrack) -> Unit)? = null,
    initialGroupMode: WearLocalGroupMode = WearLocalGroupMode.All,
    initialRevealedIndex: Int? = null,
) {
    val tracks = (library as? WearLocalLibraryState.Loaded)?.tracks.orEmpty()
    if (tracks.isEmpty()) {
        val message = when (library) {
            WearLocalLibraryState.PermissionRequired -> R.string.local_music_permission
            WearLocalLibraryState.Loading -> R.string.local_music_loading
            WearLocalLibraryState.ReadFailed -> R.string.local_music_unavailable
            is WearLocalLibraryState.Loaded -> R.string.local_music_empty
        }
        val needsPermission = library == WearLocalLibraryState.PermissionRequired
        ScreenScaffold(modifier = Modifier.testTag("wear-local-library")) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(start = 24.dp, end = 24.dp, bottom = if (library != WearLocalLibraryState.Loading) 48.dp else 0.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
            ) {
                Text(
                    stringResource(R.string.local_music),
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                )
                Text(
                    stringResource(message),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            if (library != WearLocalLibraryState.Loading) {
                EdgeButton(
                    onClick = if (needsPermission) onRequestAccess else onRefresh,
                    modifier = Modifier.align(Alignment.BottomCenter),
                    buttonSize = EdgeButtonSize.Medium,
                ) {
                    Text(
                        stringResource(if (needsPermission) R.string.allow_audio_access else R.string.refresh_library),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        return
    }

    val state = rememberTransformingLazyColumnState()
    val spec = rememberTransformationSpec()
    val scope = rememberCoroutineScope()
    var groupMode by remember(initialGroupMode) { mutableStateOf(initialGroupMode) }
    var activeGroupKey by remember { mutableStateOf<String?>(null) }

    val unknownLabel = stringResource(R.string.unknown_group)
    val groups = remember(tracks, groupMode, unknownLabel) {
        groupLocalTracks(tracks, groupMode, unknownLabel)
    }
    val activeGroup = remember(groups, activeGroupKey) {
        activeGroupKey?.let { key -> groups.firstOrNull { it.key == key } }
    }
    val visibleTracks = activeGroup?.tracks ?: tracks

    val groupModeLabel = stringResource(
        when (groupMode) {
            WearLocalGroupMode.All -> R.string.group_all
            WearLocalGroupMode.Folder -> R.string.group_folder
            WearLocalGroupMode.Artist -> R.string.group_artist
            WearLocalGroupMode.Album -> R.string.group_album
        },
    )

    ScreenScaffold(
        modifier = Modifier.testTag("wear-local-library"),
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
                        activeGroup?.title ?: stringResource(R.string.local_music),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (!canPlay) {
                item { LibraryMessage(R.string.player_not_ready) }
            }

            if (activeGroup != null) {
                item {
                    FilledTonalButton(
                        onClick = { activeGroupKey = null },
                        modifier = Modifier.fillMaxWidth()
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                            .transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                        icon = { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null) },
                        label = { Text(stringResource(R.string.back_to_groups), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                }
            } else {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                            .transformedHeight(this, spec),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        FilledTonalButton(
                            onClick = {
                                val modes = WearLocalGroupMode.entries
                                groupMode = modes[(modes.indexOf(groupMode) + 1) % modes.size]
                                activeGroupKey = null
                            },
                            modifier = Modifier.weight(1f),
                            transformation = SurfaceTransformation(spec),
                            icon = { Icon(Icons.AutoMirrored.Rounded.Sort, contentDescription = null) },
                            label = { Text(groupModeLabel, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        )
                        FilledTonalIconButton(
                            onClick = {
                                val startIndex = visibleTracks.indices.random()
                                onPlayTracks(visibleTracks, startIndex, true)
                            },
                            enabled = canPlay && visibleTracks.isNotEmpty(),
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Shuffle,
                                contentDescription = stringResource(R.string.shuffle_all),
                            )
                        }
                    }
                }
            }

            if (groupMode != WearLocalGroupMode.All && activeGroup == null) {
                items(groups, key = { it.key }) { group ->
                    val groupIcon = when (groupMode) {
                        WearLocalGroupMode.Folder -> Icons.Rounded.Folder
                        WearLocalGroupMode.Artist -> Icons.Rounded.Person
                        WearLocalGroupMode.Album -> Icons.Rounded.Album
                        WearLocalGroupMode.All -> Icons.Rounded.Folder
                    }
                    val albumCoverUri = if (groupMode == WearLocalGroupMode.Album) {
                        group.tracks.firstOrNull()?.let { it.track.artworkUri ?: it.uri.toString() }
                    } else null
                    FilledTonalButton(
                        onClick = { activeGroupKey = group.key },
                        modifier = Modifier.fillMaxWidth()
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                            .transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                        icon = {
                            if (albumCoverUri != null) {
                                WearTrackCover(artworkUri = albumCoverUri, size = 32.dp)
                            } else {
                                Icon(groupIcon, contentDescription = null)
                            }
                        },
                        label = { Text(group.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        secondaryLabel = {
                            Text(
                                pluralStringResource(R.plurals.queue_count, group.tracks.size, group.tracks.size),
                                maxLines = 1,
                            )
                        },
                    )
                }
            } else {
                itemsIndexed(visibleTracks, key = { _, entry -> entry.uri.toString() }) { index, entry ->
                    val revealState = rememberRevealState(
                        initialValue = if (index == initialRevealedIndex) RevealValue.RightRevealing else RevealValue.Covered,
                    )
                    val triggerPlayNext: () -> Unit = {
                        if (canPlay) onPlayNext(entry)
                        scope.launch { revealState.animateTo(RevealValue.Covered) }
                    }
                    val trackUri = entry.uri.toString()
                    val isCurrent = currentMediaId != null &&
                        (currentMediaId == trackUri || currentMediaId == entry.track.mediaId)
                    val displayTrack = if (entry.track.artworkUri != null) {
                        entry.track
                    } else {
                        entry.track.copy(artworkUri = trackUri, mediaId = trackUri)
                    }
                    val triggerDetail: (() -> Unit)? = onOpenTrackDetail?.let { handler ->
                        {
                            handler(entry)
                            scope.launch { revealState.animateTo(RevealValue.Covered) }
                        }
                    }
                    SwipeToReveal(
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
                        secondaryAction = triggerDetail?.let { action ->
                            {
                                SecondaryActionButton(
                                    onClick = action,
                                    icon = {
                                        Icon(
                                            imageVector = Icons.Rounded.Info,
                                            contentDescription = stringResource(R.string.song_detail_title),
                                        )
                                    },
                                )
                            }
                        },
                        onSwipePrimaryAction = triggerPlayNext,
                        revealState = revealState,
                        modifier = Modifier.fillMaxWidth()
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                            .transformedHeight(this, spec),
                    ) {
                        WearTrackRow(
                            track = displayTrack,
                            onClick = { onPlayTracks(visibleTracks, index, false) },
                            enabled = canPlay,
                            isCurrent = isCurrent,
                            isPlaying = isCurrent && isPlaying,
                            transformation = SurfaceTransformation(spec),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LibraryMessage(text: Int) {
    Text(
        stringResource(text),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
        style = MaterialTheme.typography.bodyMedium,
        textAlign = TextAlign.Center,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
