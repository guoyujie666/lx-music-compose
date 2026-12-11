package cn.guoyujie666.music.compose.wear

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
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
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import cn.guoyujie666.music.compose.core.player.SleepTimerState
import cn.guoyujie666.music.compose.wearsync.PlaybackTarget

@Composable
internal fun WearHomeBrowseScreen(
    playback: WearPlaybackState,
    onOpenLocalLibrary: () -> Unit,
    onOpenQueue: () -> Unit,
    onOpenFilePicker: () -> Unit,
    onOpenSleepTimer: () -> Unit,
    onOpenSeekSpeed: () -> Unit,
    onOpenPlaylists: () -> Unit = {},
    onOpenBackup: () -> Unit = {},
    onOpenDiscover: () -> Unit = {},
    onOpenUserApi: () -> Unit = {},
    onOpenDownloads: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onOpenSync: () -> Unit = {},
    playbackTarget: PlaybackTarget = PlaybackTarget.Watch,
    playlistCount: Int = 2,
    downloadedCount: Int = 0,
    activeUserApiName: String? = null,
) {
    val state = rememberTransformingLazyColumnState()
    val spec = rememberTransformationSpec()
    val timerSub = when (val timer = playback.sleepTimer) {
        SleepTimerState.Off -> null
        SleepTimerState.WaitingForTrack -> stringResource(R.string.sleep_timer_waiting_track)
        is SleepTimerState.CountingDown -> stringResource(
            R.string.sleep_timer_remaining,
            formatSleepRemaining(timer.remainingSeconds),
        )
    }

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
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            item {
                ListHeader(
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ListHeaderDefaults.minimumTopListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                ) { Text(stringResource(R.string.browse_title)) }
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
                            iconColor = MaterialTheme.colorScheme.primary,
                        )
                    } else {
                        ButtonDefaults.filledTonalButtonColors()
                    },
                    icon = {
                        Icon(
                            imageVector = if (isPhoneRemote) Icons.Rounded.PhoneAndroid else Icons.Rounded.Watch,
                            contentDescription = null,
                        )
                    },
                    label = {
                        Text(
                            stringResource(if (isPhoneRemote) R.string.mode_phone_remote else R.string.mode_watch_local),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    secondaryLabel = {
                        Text(
                            stringResource(if (isPhoneRemote) R.string.mode_phone_remote_sub else R.string.mode_watch_local_sub),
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
                    icon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    label = { Text(stringResource(R.string.discover_title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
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
                    secondaryLabel = { Text(pluralStringResource(R.plurals.playlist_count, playlistCount, playlistCount), maxLines = 1) },
                )
            }
            item {
                FilledTonalButton(
                    onClick = onOpenLocalLibrary,
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    icon = { Icon(painterResource(R.drawable.ic_waveform), contentDescription = null) },
                    label = { Text(stringResource(R.string.local_music), maxLines = 1, overflow = TextOverflow.Ellipsis) },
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
                    secondaryLabel = downloadedCount.takeIf { it > 0 }?.let { count ->
                        { Text(pluralStringResource(R.plurals.queue_count, count, count), maxLines = 1) }
                    },
                )
            }
            item {
                FilledTonalButton(
                    onClick = onOpenQueue,
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    icon = { Icon(Icons.AutoMirrored.Rounded.QueueMusic, contentDescription = null) },
                    label = { Text(stringResource(R.string.queue_title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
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
                    label = { Text(stringResource(R.string.user_api_title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text(
                            activeUserApiName ?: stringResource(R.string.user_api_empty),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }
            item {
                FilledTonalButton(
                    onClick = onOpenBackup,
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    icon = { Icon(Icons.Rounded.Backup, contentDescription = null) },
                    label = { Text(stringResource(R.string.backup_title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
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
                    onClick = onOpenSeekSpeed,
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    icon = { Icon(Icons.Rounded.Speed, contentDescription = null) },
                    label = { Text(stringResource(R.string.menu_seek_speed), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = { Text("%.2fx".format(playback.playbackSpeed), maxLines = 1) },
                )
            }
            item {
                FilledTonalButton(
                    onClick = onOpenSleepTimer,
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    icon = { Icon(Icons.Rounded.Timer, contentDescription = null) },
                    label = { Text(stringResource(R.string.menu_sleep_timer), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = timerSub?.let { sub -> { Text(sub, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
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
        }
    }
}
