@file:OptIn(com.google.android.horologist.annotations.ExperimentalHorologistApi::class)

package cn.guoyujie666.music.compose.wear

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.LocalContentColor
import androidx.wear.compose.material3.ProgressIndicatorDefaults
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import com.google.android.horologist.audio.ui.material3.components.actions.SettingsButton
import com.google.android.horologist.audio.ui.material3.components.actions.SettingsButtonDefaults
import com.google.android.horologist.audio.ui.material3.components.actions.VolumeButton
import com.google.android.horologist.media.ui.material3.components.animated.AnimatedMediaControlButtons
import com.google.android.horologist.media.ui.material3.components.ButtonGroupLayout
import com.google.android.horologist.media.ui.material3.components.ButtonGroupLayoutDefaults
import com.google.android.horologist.media.ui.material3.components.animated.AnimatedPlayPauseProgressButton
import com.google.android.horologist.media.ui.material3.components.animated.AnimatedSeekToNextButton
import com.google.android.horologist.media.ui.material3.components.animated.AnimatedSeekToPreviousButton
import com.google.android.horologist.media.ui.material3.components.display.LoadingMediaDisplay
import com.google.android.horologist.media.ui.material3.components.display.MessageMediaDisplay
import com.google.android.horologist.media.ui.material3.components.display.NothingPlayingDisplay
import com.google.android.horologist.media.ui.material3.screens.player.PlayerScreen as HorologistPlayerScreen
import com.google.android.horologist.media.ui.state.model.TrackPositionUiModel
import cn.guoyujie666.music.compose.wear.settings.WearPlayerCrownMode
import cn.guoyujie666.music.compose.wearsync.PlaybackTarget
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.flow.emptyFlow

@Composable
internal fun NowPlayingScreen(
    playback: WearPlaybackState,
    onPlaybackAction: ((WearPlaybackAction) -> Unit)?,
    onOpenMore: () -> Unit,
    onOpenVolume: () -> Unit,
    onOpenLibrary: () -> Unit,
    appearance: WearPlayerAppearance = rememberWearPlayerAppearance(playback),
    coverFlowPending: WearCoverFlowPending? = null,
    onRetryCoverFlow: () -> Unit = {},
    onCancelCoverFlow: () -> Unit = {},
    playerCrownMode: WearPlayerCrownMode = WearPlayerCrownMode.AudioVolume,
    playerCrownActive: Boolean = false,
    playbackTarget: PlaybackTarget = PlaybackTarget.Watch,
    remoteVolumePercent: Int = 70,
    onSetRemoteVolume: (Int) -> Unit = {},
) {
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
    val enabled = playback.currentTrack != null && onPlaybackAction != null && coverFlowPending == null

    MaterialTheme(colorScheme = appearance.colors) {
        val isWatch = LocalWatchWindow.current
        NowPlayingCrownLayer(
            active = playerCrownActive,
            mode = playerCrownMode,
            remote = playbackTarget == PlaybackTarget.Phone,
            remoteVolumePercent = remoteVolumePercent,
            onSetRemoteVolume = onSetRemoteVolume,
            playback = playback,
            onPlaybackAction = onPlaybackAction.takeUnless { coverFlowPending != null },
        ) {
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
                        coverFlowPending != null -> PlayingTrackInfo(coverFlowPending.track)
                        errorMessage != null -> MessageMediaDisplay(message = errorMessage)
                        playback.currentTrack == null -> NothingPlayingDisplay()
                        playback.isBuffering -> LoadingMediaDisplay()
                        else -> PlayingTrackInfo(playback.currentTrack)
                    }
                },
                controlButtons = {
                    val toggle: () -> Unit = { onPlaybackAction?.invoke(WearPlaybackAction.TogglePlaying) }
                    if (coverFlowPending != null) {
                        PendingCoverFlowControls(coverFlowPending, onRetryCoverFlow, onCancelCoverFlow)
                    } else AnimatedMediaControlButtons(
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
                        coverFlowPending = coverFlowPending,
                        onCancelCoverFlow = onCancelCoverFlow,
                    )
                },
                background = {
                    if (LocalWearBackdrop.current == null) {
                        WearPlayerBackdrop(appearance, Modifier.matchParentSize())
                    }
                },
            )
        }
        }
    }
}

/** Use the same Horologist slots/constraints as the regular media buttons.
 * No extra row or overlay: pending loading occupies exactly the center button. */
@Composable
private fun PendingCoverFlowControls(
    pending: WearCoverFlowPending, onRetry: () -> Unit, onCancel: () -> Unit,
) {
    val action = if (pending.loading) onCancel else onRetry
    val label = stringResource(if (pending.loading) R.string.action_cancel else R.string.retry)
    val status = if (pending.loading) stringResource(R.string.loading)
        else pending.error ?: stringResource(R.string.playback_failed)
    val untouched = remember { mutableStateOf(false) }
    ButtonGroupLayout(
        modifier = Modifier.size(width = 196.dp, height = 70.dp),
        leftButton = { interaction ->
            AnimatedSeekToPreviousButton(
                onClick = {}, enabled = false,
                modifier = Modifier.weight(1f).animateWidth(interaction).fillMaxSize(),
                interactionSource = interaction,
                buttonPadding = PaddingValues(horizontal = 3.dp, vertical = 6.dp),
            )
        },
        middleButton = { interaction ->
            val middleSize = ButtonGroupLayoutDefaults.middleButtonSize
            AnimatedPlayPauseProgressButton(
                onPlayClick = action,
                onPauseClick = action,
                enabled = true,
                playing = false,
                trackPositionUiModel = TrackPositionUiModel.Hidden,
                interactionSource = interaction,
                isAnyButtonPressed = untouched,
                rotateProgressIndicator = remember { emptyFlow<Unit>() },
                modifier = Modifier.weight(.5f).minWidth(middleSize).animateWidth(interaction)
                    .requiredHeight(middleSize)
                    .testTag("wear-cover-flow-pending-control").semantics {
                        contentDescription = label
                        stateDescription = status
                    },
            ) {
                if (pending.loading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(24.dp).testTag("wear-cover-flow-loading"),
                        colors = ProgressIndicatorDefaults.colors(
                            indicatorColor = LocalContentColor.current,
                            trackColor = LocalContentColor.current.copy(alpha = .18f),
                        ),
                        strokeWidth = 3.dp,
                    )
                } else {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(24.dp))
                }
            }
        },
        rightButton = { interaction ->
            AnimatedSeekToNextButton(
                onClick = {}, enabled = false,
                modifier = Modifier.weight(1f).animateWidth(interaction).fillMaxSize(),
                interactionSource = interaction,
                buttonPadding = PaddingValues(horizontal = 3.dp, vertical = 6.dp),
            )
        },
    )
}

@Composable
private fun PlayingTrackInfo(track: WearTrack) {
    val density = LocalDensity.current
    // Keep the same two line slots as the loading display, including at large font scales.
    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(1f))) {
        AnimatedContent(track.title to track.artist, label = "playingTrack") { (title, artist) ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth(0.67f).height(20.dp), contentAlignment = Alignment.Center) {
                    Text(
                        title, modifier = Modifier.scrollLongTitle(), maxLines = 1,
                        style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Box(Modifier.fillMaxWidth(0.73f).height(18.dp), contentAlignment = Alignment.Center) {
                    Text(
                        artist, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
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
    coverFlowPending: WearCoverFlowPending?,
    onCancelCoverFlow: () -> Unit,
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
            if (coverFlowPending != null) {
                SettingsButton(
                    onClick = {},
                    enabled = false,
                    imageVector = playModeIcon(playback.playMode),
                    contentDescription = stringResource(playModeLabelRes(playback.playMode)),
                )
            } else if (emptyPlayer) {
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
                onClick = if (coverFlowPending != null) onCancelCoverFlow else onOpenMore,
                imageVector = if (coverFlowPending != null) Icons.Rounded.Close else Icons.Rounded.MoreHoriz,
                contentDescription = stringResource(if (coverFlowPending != null) R.string.action_cancel else R.string.more_options),
            )
        }
    }
}
