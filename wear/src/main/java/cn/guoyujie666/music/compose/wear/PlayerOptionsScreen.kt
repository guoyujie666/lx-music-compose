package cn.guoyujie666.music.compose.wear

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Comment
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ListHeaderDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Slider
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import cn.guoyujie666.music.compose.core.player.SleepTimerState
import kotlin.math.roundToInt

@Composable
internal fun PlayerOptionsScreen(
    playback: WearPlaybackState,
    onPlaybackAction: ((WearPlaybackAction) -> Unit)?,
    onOpenQueue: () -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenSeekSpeed: () -> Unit,
    onOpenSleepTimer: () -> Unit,
    onOpenFilePicker: () -> Unit,
    isCurrentLoved: Boolean = false,
    onToggleLoveCurrent: () -> Unit = {},
    onAddCurrentToPlaylist: () -> Unit = {},
    onOpenCurrentDetail: () -> Unit = {},
    onOpenPlaylists: () -> Unit = {},
    onOpenComments: () -> Unit = {},
    onOpenSourceSwitch: () -> Unit = {},
    onOpenUserApi: () -> Unit = {},
    onOpenDownloads: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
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
                ) { Text(stringResource(R.string.more_options)) }
            }
            if (playback.currentTrack != null) {
                item {
                    FilledTonalButton(
                        onClick = onToggleLoveCurrent,
                        modifier = Modifier.fillMaxWidth()
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                            .transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                        colors = if (isCurrentLoved) {
                            ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.primary,
                                iconColor = MaterialTheme.colorScheme.primary,
                            )
                        } else {
                            ButtonDefaults.filledTonalButtonColors()
                        },
                        icon = {
                            Icon(
                                imageVector = if (isCurrentLoved) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                contentDescription = null,
                            )
                        },
                        label = {
                            Text(
                                stringResource(if (isCurrentLoved) R.string.song_unlike else R.string.song_like),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                }
                item {
                    FilledTonalButton(
                        onClick = onAddCurrentToPlaylist,
                        modifier = Modifier.fillMaxWidth()
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                            .transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                        icon = { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = null) },
                        label = { Text(stringResource(R.string.song_add_to_playlist), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                }
                item {
                    FilledTonalButton(
                        onClick = onOpenComments,
                        modifier = Modifier.fillMaxWidth()
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                            .transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                        icon = { Icon(Icons.AutoMirrored.Rounded.Comment, contentDescription = null) },
                        label = { Text(stringResource(R.string.comments_title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                }
                item {
                    FilledTonalButton(
                        onClick = onOpenSourceSwitch,
                        modifier = Modifier.fillMaxWidth()
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                            .transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                        icon = { Icon(Icons.Rounded.SwapHoriz, contentDescription = null) },
                        label = { Text(stringResource(R.string.source_switch_title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                }
            }
            item {
                FilledTonalButton(
                    onClick = onOpenQueue,
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    icon = { Icon(painterResource(R.drawable.ic_queue), contentDescription = null) },
                    label = { Text(stringResource(R.string.queue_title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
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
                )
            }
            item {
                FilledTonalButton(
                    onClick = onOpenLibrary,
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
                )
            }
            item {
                FilledTonalButton(
                    onClick = { onPlaybackAction?.invoke(WearPlaybackAction.CyclePlayMode) },
                    enabled = onPlaybackAction != null,
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    icon = { Icon(playModeIcon(playback.playMode), contentDescription = null) },
                    label = { Text(stringResource(R.string.play_mode_label), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = { Text(stringResource(playModeLabelRes(playback.playMode)), maxLines = 1, overflow = TextOverflow.Ellipsis) },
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
                    label = { Text(stringResource(R.string.seek_speed_title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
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
                    label = { Text(stringResource(R.string.sleep_timer_title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = timerSub?.let { sub -> { Text(sub, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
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
                )
            }
            if (playback.currentTrack != null) {
                item {
                    FilledTonalButton(
                        onClick = onOpenCurrentDetail,
                        modifier = Modifier.fillMaxWidth()
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                            .transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                        icon = { Icon(Icons.Rounded.Info, contentDescription = null) },
                        label = { Text(stringResource(R.string.song_detail_title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                }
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
        }
    }
}

@Composable
internal fun PlayerVolumeScreen() {
    val context = LocalContext.current
    val audioManager = remember(context) { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val maxVolume = remember(audioManager) { audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    var currentVolume by remember(audioManager) {
        mutableIntStateOf(audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(0, maxVolume))
    }
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    DisposableEffect(context, audioManager, maxVolume) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                currentVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(0, maxVolume)
            }
        }
        val filter = IntentFilter("android.media.VOLUME_CHANGED_ACTION")
        runCatching {
            ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        }
        onDispose {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    fun applyVolume(next: Int) {
        val clamped = next.coerceIn(0, maxVolume)
        if (clamped != currentVolume) {
            currentVolume = clamped
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, clamped, 0)
        }
    }

    ScreenScaffold { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
                .onRotaryScrollEvent { event ->
                    val delta = when {
                        event.verticalScrollPixels > 0f -> 1
                        event.verticalScrollPixels < 0f -> -1
                        else -> 0
                    }
                    if (delta != 0) applyVolume(currentVolume + delta)
                    delta != 0
                }
                .focusRequester(focusRequester)
                .focusable(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        ) {
            Text(stringResource(R.string.volume), style = MaterialTheme.typography.titleMedium)
            Slider(
                value = currentVolume,
                onValueChange = ::applyVolume,
                valueProgression = 0..maxVolume,
                segmented = maxVolume <= 15,
            )
            val percent = ((currentVolume.toFloat() / maxVolume) * 100f).roundToInt()
            Text("$percent%", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun RemotePhoneVolumeScreen(
    volumePercent: Int,
    onSetVolumePercent: (Int) -> Unit,
) {
    var localPercent by remember(volumePercent) { mutableIntStateOf(volumePercent.coerceIn(0, 100)) }
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    fun applyPercent(next: Int) {
        val clamped = next.coerceIn(0, 100)
        if (clamped != localPercent) {
            localPercent = clamped
            onSetVolumePercent(clamped)
        }
    }

    ScreenScaffold { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
                .onRotaryScrollEvent { event ->
                    val delta = when {
                        event.verticalScrollPixels > 0f -> 5
                        event.verticalScrollPixels < 0f -> -5
                        else -> 0
                    }
                    if (delta != 0) applyPercent(localPercent + delta)
                    delta != 0
                }
                .focusRequester(focusRequester)
                .focusable(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        ) {
            Text(stringResource(R.string.mode_phone_remote), style = MaterialTheme.typography.titleMedium)
            Slider(
                value = localPercent / 5,
                onValueChange = { step -> applyPercent(step * 5) },
                valueProgression = 0..20,
                segmented = false,
            )
            Text(
                stringResource(R.string.sync_remote_volume, localPercent),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
