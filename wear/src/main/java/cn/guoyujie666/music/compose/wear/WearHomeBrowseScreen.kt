package cn.guoyujie666.music.compose.wear

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ListHeaderDefaults
import androidx.wear.compose.material3.ListSubHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import cn.guoyujie666.music.compose.wearsync.PlaybackTarget

/**
 * Wear OS Music Library Hub (Page 0):
 * - Displays the active track at the top when playing for one-tap jump to Now Playing.
 * - Surfaces compact top-level entries for Search, Local Music (Level-2), Playlists, Discover, and Downloads.
 * - Keeps secondary tools (Phone Sync, Local Files, Settings) reachable in one short scroll.
 */
@Composable
internal fun WearHomeBrowseScreen(
    playback: WearPlaybackState,
    onOpenLocalLibrary: () -> Unit,
    onOpenFilePicker: () -> Unit,
    onOpenPlaylists: () -> Unit = {},
    onOpenDiscover: () -> Unit = {},
    onOpenSearch: () -> Unit = onOpenDiscover,
    onOpenDownloads: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onOpenSync: () -> Unit = {},
    playbackTarget: PlaybackTarget = PlaybackTarget.Watch,
    playlistCount: Int = 2,
    downloadedCount: Int = 0,
    localLibrary: WearLocalLibraryState = WearLocalLibraryState.Loaded(emptyList()),
    onOpenNowPlaying: () -> Unit = {},
    onRequestLibraryAccess: () -> Unit = onOpenLocalLibrary,
) {
    val state = rememberTransformingLazyColumnState()
    val spec = rememberTransformationSpec()
    val localTracks = (localLibrary as? WearLocalLibraryState.Loaded)?.tracks.orEmpty()
    val currentTrack = playback.currentTrack
    val isCurrentOnline = currentTrack != null && (
        playback.currentOnlineSong != null ||
            playback.currentMediaId?.let { !isLocalAudioReference(it) } == true
        )

    ScreenScaffold(
        modifier = Modifier.testTag("wear-browse-home"),
        scrollState = state,
        scrollIndicator = { CaptureAwareScrollIndicator(state) },
    ) { padding ->
        TransformingLazyColumn(
            state = state,
            contentPadding = padding,
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            item {
                ListHeader(
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ListHeaderDefaults.minimumTopListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                ) { Text(stringResource(R.string.browse_title)) }
            }

            // 1. Active Now Playing card (clearly shows online or local track right on the home hub)
            if (currentTrack != null) {
                item {
                    ListSubHeader(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                    ) {
                        Text(
                            stringResource(
                                if (isCurrentOnline) R.string.home_now_playing_online else R.string.home_now_playing_local,
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                item {
                    WearTrackRow(
                        track = currentTrack,
                        onClick = onOpenNowPlaying,
                        isCurrent = true,
                        isPlaying = playback.isPlaying,
                        modifier = Modifier
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                            .transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                    )
                }
            }

            // 2. Primary Library Entries (Local Music is a Level-2 page so Settings stays reachable)
            item {
                FilledTonalButton(
                    onClick = onOpenSearch,
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        iconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ),
                    icon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    label = { Text(stringResource(R.string.search_title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
            item {
                val needsPermission = localLibrary == WearLocalLibraryState.PermissionRequired
                val localSubtitle = when (localLibrary) {
                    WearLocalLibraryState.PermissionRequired -> stringResource(R.string.allow_audio_access)
                    WearLocalLibraryState.Loading -> stringResource(R.string.local_music_loading)
                    WearLocalLibraryState.ReadFailed -> stringResource(R.string.local_music_unavailable)
                    is WearLocalLibraryState.Loaded -> if (localTracks.isNotEmpty()) {
                        pluralStringResource(R.plurals.queue_count, localTracks.size, localTracks.size)
                    } else {
                        stringResource(R.string.local_music_empty)
                    }
                }
                FilledTonalButton(
                    onClick = if (needsPermission) onRequestLibraryAccess else onOpenLocalLibrary,
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    icon = { Icon(Icons.AutoMirrored.Rounded.QueueMusic, contentDescription = null) },
                    label = { Text(stringResource(R.string.local_music), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = { Text(localSubtitle, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
            item {
                FilledTonalButton(
                    onClick = onOpenPlaylists,
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    icon = { Icon(Icons.Rounded.LibraryMusic, contentDescription = null) },
                    label = { Text(stringResource(R.string.playlists_title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text(
                            pluralStringResource(R.plurals.playlist_count, playlistCount, playlistCount),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }
            item {
                FilledTonalButton(
                    onClick = onOpenDiscover,
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    icon = { Icon(Icons.Rounded.Explore, contentDescription = null) },
                    label = { Text(stringResource(R.string.discover_title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
            item {
                FilledTonalButton(
                    onClick = onOpenDownloads,
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    icon = { Icon(Icons.Rounded.Download, contentDescription = null) },
                    label = { Text(stringResource(R.string.downloads_title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = if (downloadedCount > 0) {
                        {
                            Text(
                                pluralStringResource(R.plurals.queue_count, downloadedCount, downloadedCount),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    } else null,
                )
            }

            // 3. Tools & Settings
            item {
                ListSubHeader(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                ) { Text(stringResource(R.string.home_more_tools)) }
            }
            item {
                val isPhoneRemote = playbackTarget == PlaybackTarget.Phone
                FilledTonalButton(
                    onClick = onOpenSync,
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    colors = if (isPhoneRemote) {
                        ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    } else ButtonDefaults.filledTonalButtonColors(),
                    icon = {
                        Icon(
                            if (isPhoneRemote) Icons.Rounded.PhoneAndroid else Icons.Rounded.Watch,
                            contentDescription = null,
                        )
                    },
                    label = { Text(stringResource(R.string.sync_title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = if (isPhoneRemote) {
                        {
                            Text(
                                stringResource(R.string.mode_phone_remote),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    } else null,
                )
            }
            item {
                FilledTonalButton(
                    onClick = onOpenFilePicker,
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    icon = { Icon(Icons.Rounded.FolderOpen, contentDescription = null) },
                    label = { Text(stringResource(R.string.menu_files), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
            item {
                FilledTonalButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    icon = { Icon(Icons.Rounded.Settings, contentDescription = null) },
                    label = { Text(stringResource(R.string.settings_title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
            item { Spacer(Modifier.height(12.dp)) }
        }
    }
}
