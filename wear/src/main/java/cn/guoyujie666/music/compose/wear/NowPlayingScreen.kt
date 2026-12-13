@file:OptIn(com.google.android.horologist.annotations.ExperimentalHorologistApi::class)

package cn.guoyujie666.music.compose.wear

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import cn.guoyujie666.music.compose.playerappearance.PlayerArtworkBackdrop
import com.google.android.horologist.audio.ui.material3.components.actions.SettingsButton
import com.google.android.horologist.audio.ui.material3.components.actions.SettingsButtonDefaults
import com.google.android.horologist.audio.ui.material3.components.actions.VolumeButton
import com.google.android.horologist.media.ui.material3.components.animated.AnimatedMediaControlButtons
import com.google.android.horologist.media.ui.material3.components.animated.AnimatedMediaInfoDisplay
import com.google.android.horologist.media.ui.material3.components.animated.AnimatedSeekToNextButton
import com.google.android.horologist.media.ui.material3.components.animated.AnimatedSeekToPreviousButton
import com.google.android.horologist.media.ui.material3.components.display.MessageMediaDisplay
import com.google.android.horologist.media.ui.material3.components.display.NothingPlayingDisplay
import com.google.android.horologist.media.ui.material3.screens.player.PlayerScreen as HorologistPlayerScreen
import com.google.android.horologist.media.ui.state.model.MediaUiModel
import com.google.android.horologist.media.ui.state.model.TrackPositionUiModel
import kotlin.time.Duration.Companion.milliseconds

@Composable
internal fun NowPlayingScreen(
    playback: WearPlaybackState,
    onPlaybackAction: ((WearPlaybackAction) -> Unit)?,
    onOpenMore: () -> Unit,
    onOpenVolume: () -> Unit,
    onOpenLibrary: () -> Unit,
) {
    val artwork = rememberWearPlayerArtwork(
        playback.currentTrack?.artworkUri ?: playback.currentMediaId?.takeIf(::isLocalAudioReference),
    )
    val playerColors = rememberWearPlayerColors(artwork?.seed)
    val trackPosition = remember(playback.currentTrack, playback.positionMs, playback.durationMs) {
        val duration = playback.durationMs
        val progress = playback.progress
        if (playback.currentTrack != null && duration > 0L && progress != null) {
            TrackPositionUiModel.Actual(
                percent = progress,
                duration = duration.milliseconds,
                position = playback.positionMs.coerceIn(0L, duration).milliseconds,
            )
        } else {
            TrackPositionUiModel.Hidden
        }
    }
    val mediaModel = remember(playback.currentMediaId, playback.currentTrack) {
        playback.currentTrack?.let { track ->
            MediaUiModel.Ready(
                id = playback.currentMediaId ?: track.title,
                title = track.title,
                subtitle = track.artist,
            )
        }
    }
    val enabled = playback.currentTrack != null && onPlaybackAction != null

    MaterialTheme(colorScheme = playerColors) {
        val isWatch = LocalWatchWindow.current
        ScreenScaffold { _ ->
            HorologistPlayerScreen(
                modifier = if (isWatch) Modifier.fillMaxSize() else Modifier.fillMaxSize().safeDrawingPadding(),
                mediaDisplay = {
                    val errorMessage = when (playback.error) {
                        WearPlaybackError.SessionUnavailable -> stringResource(R.string.session_unavailable)
                        WearPlaybackError.ReadFailed -> stringResource(R.string.playback_failed) +
                            (playback.playbackErrorCode?.let { " ($it)" } ?: "")
                        null -> null
                    }
                    when {
                        errorMessage != null -> MessageMediaDisplay(message = errorMessage)
                        mediaModel != null -> AnimatedMediaInfoDisplay(
                            media = mediaModel,
                            loading = playback.isBuffering,
                        )
                        else -> NothingPlayingDisplay()
                    }
                },
                controlButtons = {
                    val toggle: () -> Unit = { onPlaybackAction?.invoke(WearPlaybackAction.TogglePlaying) }
                    AnimatedMediaControlButtons(
                        modifier = Modifier.size(width = 196.dp, height = 70.dp),
                        onPlayButtonClick = toggle,
                        onPauseButtonClick = toggle,
                        playPauseButtonEnabled = enabled,
                        playing = playback.isPlaying || playback.isBuffering,
                        leftButton = { interaction ->
                            AnimatedSeekToPreviousButton(
                                onClick = { onPlaybackAction?.invoke(WearPlaybackAction.Previous) },
                                enabled = enabled && playback.canSkipPrevious,
                                modifier = Modifier.weight(1f).animateWidth(interaction).fillMaxSize(),
                                interactionSource = interaction,
                                buttonPadding = PaddingValues(horizontal = 3.dp, vertical = 6.dp),
                            )
                        },
                        rightButton = { interaction ->
                            AnimatedSeekToNextButton(
                                onClick = { onPlaybackAction?.invoke(WearPlaybackAction.Next) },
                                enabled = enabled && playback.canSkipNext,
                                modifier = Modifier.weight(1f).animateWidth(interaction).fillMaxSize(),
                                interactionSource = interaction,
                                buttonPadding = PaddingValues(horizontal = 3.dp, vertical = 6.dp),
                            )
                        },
                        trackPositionUiModel = trackPosition,
                    )
                },
                buttons = {
                    BottomPlayerActions(
                        playback = playback,
                        onPlaybackAction = onPlaybackAction,
                        onOpenVolume = onOpenVolume,
                        onOpenMore = onOpenMore,
                        onOpenLibrary = onOpenLibrary,
                    )
                },
                background = {
                    PlayerArtworkBackdrop(
                        artwork = artwork,
                        surface = artwork?.seed?.let { lerp(playerColors.surfaceContainer, Color(it), 0.32f) }
                            ?: playerColors.surfaceContainer,
                        scrimStrength = 0.76f,
                        modifier = Modifier.matchParentSize(),
                    )
                },
            )
        }
    }
}

internal fun playModeIcon(mode: WearPlayMode): ImageVector = when (mode) {
    WearPlayMode.ListLoop -> Icons.Rounded.Repeat
    WearPlayMode.SingleLoop -> Icons.Rounded.RepeatOne
    WearPlayMode.ListOrder -> Icons.AutoMirrored.Rounded.PlaylistPlay
    WearPlayMode.Random -> Icons.Rounded.Shuffle
    WearPlayMode.StopAfterTrack -> Icons.Rounded.StopCircle
}

internal fun playModeLabelRes(mode: WearPlayMode): Int = when (mode) {
    WearPlayMode.ListLoop -> R.string.repeat_mode_all
    WearPlayMode.SingleLoop -> R.string.repeat_mode_one
    WearPlayMode.ListOrder -> R.string.repeat_mode_off
    WearPlayMode.Random -> R.string.play_mode_random
    WearPlayMode.StopAfterTrack -> R.string.play_mode_stop_after
}

@Composable
private fun BottomPlayerActions(
    playback: WearPlaybackState,
    onPlaybackAction: ((WearPlaybackAction) -> Unit)?,
    onOpenVolume: () -> Unit,
    onOpenMore: () -> Unit,
    onOpenLibrary: () -> Unit,
) {
    val emptyPlayer = playback.currentTrack == null
    val activeButtonColors = SettingsButtonDefaults.buttonColors().copy(
        containerColor = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    )

    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(48.dp)) {
            VolumeButton(
                onVolumeClick = onOpenVolume,
                imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                contentDescription = stringResource(R.string.volume),
            )
        }
        Box(Modifier.size(48.dp)) {
            if (emptyPlayer) {
                SettingsButton(
                    onClick = onOpenLibrary,
                    imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                    contentDescription = stringResource(R.string.local_music),
                    buttonColors = activeButtonColors,
                )
            } else {
                val highlighted = playback.playMode != WearPlayMode.ListOrder
                SettingsButton(
                    onClick = { onPlaybackAction?.invoke(WearPlaybackAction.CyclePlayMode) },
                    enabled = onPlaybackAction != null,
                    imageVector = playModeIcon(playback.playMode),
                    contentDescription = stringResource(playModeLabelRes(playback.playMode)),
                    buttonColors = if (highlighted) activeButtonColors else SettingsButtonDefaults.buttonColors(),
                )
            }
        }
        Box(Modifier.size(48.dp)) {
            SettingsButton(
                onClick = onOpenMore,
                imageVector = Icons.Rounded.MoreHoriz,
                contentDescription = stringResource(R.string.more_options),
            )
        }
    }
}
