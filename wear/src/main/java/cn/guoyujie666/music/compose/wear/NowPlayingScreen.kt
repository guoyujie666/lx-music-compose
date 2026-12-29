@file:OptIn(com.google.android.horologist.annotations.ExperimentalHorologistApi::class)

package cn.guoyujie666.music.compose.wear

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import cn.guoyujie666.music.compose.core.audio.SoundEffectSettings

@Composable
internal fun NowPlayingScreen(
    playback: WearPlaybackState,
    onPlaybackAction: ((WearPlaybackAction) -> Unit)?,
    onOpenMore: () -> Unit,
    onOpenVolume: () -> Unit,
    onOpenLibrary: () -> Unit,
    soundEffect: SoundEffectSettings = SoundEffectSettings(),
    onOpenSoundEffect: (() -> Unit)? = null,
    appearance: WearPlayerAppearance = rememberWearPlayerAppearance(playback),
    drawBackdrop: Boolean = true,
) {
    val enabled = playback.currentTrack != null && onPlaybackAction != null
    val round = LocalConfiguration.current.isScreenRound

    MaterialTheme(colorScheme = appearance.colors) {
        val isWatch = LocalWatchWindow.current
        ScreenScaffold { _ ->
            Box(
                modifier = if (isWatch) Modifier.fillMaxSize() else Modifier.fillMaxSize().safeDrawingPadding(),
            ) {
                if (drawBackdrop && LocalWearBackdrop.current == null) {
                    WearPlayerBackdrop(appearance, Modifier.matchParentSize())
                }

                // Balanced circular watch-face geometry:
                // 1. Top track header safely below curved TimeText
                // 2. Middle 3 transport controls mathematically centered on the watch face
                // 3. Bottom 3 glassmorphic quick actions neatly tucked inside circular chord
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = if (round) 27.dp else 16.dp)
                        .fillMaxWidth()
                        .height(40.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    val errorMessage = when (playback.error) {
                        WearPlaybackError.SessionUnavailable -> stringResource(R.string.session_unavailable)
                        WearPlaybackError.ReadFailed -> stringResource(R.string.playback_failed) +
                            (playback.playbackErrorCode?.let { " ($it)" } ?: "")
                        null -> null
                    }
                    when {
                        errorMessage != null -> Text(
                            text = errorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(0.76f),
                        )
                        playback.currentTrack == null -> if (!playback.isReady) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                            )
                        } else {
                            Text(
                                text = stringResource(R.string.nothing_playing),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        else -> PlayingTrackInfo(playback.currentTrack)
                    }
                }

                Box(
                    modifier = Modifier.align(Alignment.Center),
                    contentAlignment = Alignment.Center,
                ) {
                    PrimaryTransportControls(
                        playback = playback,
                        enabled = enabled,
                        onPlaybackAction = onPlaybackAction,
                    )
                }

                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = if (round) 20.dp else 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    BottomPlayerActions(
                        playback = playback,
                        soundEffect = soundEffect,
                        onPlaybackAction = onPlaybackAction,
                        onOpenVolume = onOpenVolume,
                        onOpenSoundEffect = onOpenSoundEffect,
                        onOpenMore = onOpenMore,
                        onOpenLibrary = onOpenLibrary,
                    )
                }
            }
        }
    }
}

@Composable
private fun PrimaryTransportControls(
    playback: WearPlaybackState,
    enabled: Boolean,
    onPlaybackAction: ((WearPlaybackAction) -> Unit)?,
) {
    val primary = MaterialTheme.colorScheme.primary
    val sideContainer = lerp(MaterialTheme.colorScheme.surfaceContainerHigh, primary, 0.16f).copy(alpha = 0.58f)
    val sideContent = MaterialTheme.colorScheme.primary
    val playContainer = primary
    val playContent = MaterialTheme.colorScheme.onPrimary
    val ringTrack = primary.copy(alpha = 0.22f)
    val ringProgress = primary

    val livePosFlow = LocalWearPlaybackPositionFlow.current
    val livePositionMs = livePosFlow?.collectAsStateWithLifecycle()?.value ?: playback.positionMs
    val progress = if (playback.durationMs > 0L) {
        (livePositionMs.toFloat() / playback.durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        (playback.progress ?: 0f).coerceIn(0f, 1f)
    }
    val animatedProgress by animateFloatAsState(
        targetValue = progress,
        animationSpec = tween(durationMillis = 220),
        label = "wearTrackProgress",
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TonalCapsuleActionButton(
            icon = Icons.Rounded.SkipPrevious,
            contentDescription = stringResource(R.string.previous_track),
            enabled = enabled && playback.canSkipPrevious,
            containerColor = sideContainer,
            contentColor = sideContent,
            borderTint = primary,
            modifier = Modifier.size(width = 58.dp, height = 45.dp),
            iconSize = 23.dp,
            onClick = { onPlaybackAction?.invoke(WearPlaybackAction.Previous) },
        )

        // Focal circular Play/Pause with snug progress ring
        val playInteraction = remember { MutableInteractionSource() }
        val playPressed by playInteraction.collectIsPressedAsState()
        val playScale by animateFloatAsState(if (playPressed) 0.92f else 1f, tween(90), label = "playScale")
        val playLabel = stringResource(if (playback.isPlaying) R.string.pause else R.string.play)

        Box(
            modifier = Modifier.size(60.dp).scale(playScale),
            contentAlignment = Alignment.Center,
        ) {
            if (playback.currentTrack != null && playback.durationMs > 0L) {
                Canvas(Modifier.fillMaxSize()) {
                    val strokePx = 3.2.dp.toPx()
                    val inset = strokePx / 2f
                    val arcSize = Size(size.width - strokePx, size.height - strokePx)
                    drawArc(
                        color = ringTrack,
                        startAngle = -90f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = arcSize,
                        style = Stroke(width = strokePx, cap = StrokeCap.Round),
                    )
                    if (animatedProgress > 0.002f) {
                        drawArc(
                            color = ringProgress,
                            startAngle = -90f,
                            sweepAngle = animatedProgress * 360f,
                            useCenter = false,
                            topLeft = Offset(inset, inset),
                            size = arcSize,
                            style = Stroke(width = strokePx, cap = StrokeCap.Round),
                        )
                    }
                }
            }
            Box(
                modifier = Modifier
                    .size(49.dp)
                    .clip(CircleShape)
                    .background(if (enabled) playContainer else playContainer.copy(alpha = 0.38f))
                    .semantics { contentDescription = playLabel }
                    .clickable(
                        interactionSource = playInteraction,
                        indication = null,
                        enabled = enabled,
                        role = Role.Button,
                        onClick = { onPlaybackAction?.invoke(WearPlaybackAction.TogglePlaying) },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (playback.isBuffering) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.5.dp,
                    )
                } else {
                    Icon(
                        imageVector = if (playback.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = playContent,
                        modifier = Modifier.size(26.dp),
                    )
                }
            }
        }

        TonalCapsuleActionButton(
            icon = Icons.Rounded.SkipNext,
            contentDescription = stringResource(R.string.next_track),
            enabled = enabled && playback.canSkipNext,
            containerColor = sideContainer,
            contentColor = sideContent,
            borderTint = primary,
            modifier = Modifier.size(width = 58.dp, height = 45.dp),
            iconSize = 23.dp,
            onClick = { onPlaybackAction?.invoke(WearPlaybackAction.Next) },
        )
    }
}

@Composable
private fun PlayingTrackInfo(track: WearTrack) {
    val density = LocalDensity.current
    // Keep the same two line slots even at large font scales.
    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(1f))) {
        AnimatedContent(track.title to track.artist, label = "playingTrack") { (title, artist) ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth(0.72f).height(21.dp), contentAlignment = Alignment.Center) {
                    Text(
                        text = title,
                        modifier = Modifier.scrollLongTitle(),
                        maxLines = 1,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Spacer(Modifier.height(1.dp))
                Box(Modifier.fillMaxWidth(0.70f).height(17.dp), contentAlignment = Alignment.Center) {
                    Text(
                        text = artist,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.88f),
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
    soundEffect: SoundEffectSettings,
    onPlaybackAction: ((WearPlaybackAction) -> Unit)?,
    onOpenVolume: () -> Unit,
    onOpenSoundEffect: (() -> Unit)?,
    onOpenMore: () -> Unit,
    onOpenLibrary: () -> Unit,
) {
    val emptyPlayer = playback.currentTrack == null
    val primary = MaterialTheme.colorScheme.primary
    val pillContainer = lerp(MaterialTheme.colorScheme.surfaceContainerHigh, primary, 0.16f).copy(alpha = 0.56f)
    val pillContent = primary
    val activeContainer = lerp(MaterialTheme.colorScheme.primaryContainer, primary, 0.24f).copy(alpha = 0.82f)
    val activeContent = MaterialTheme.colorScheme.onPrimaryContainer

    Row(
        horizontalArrangement = Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TonalCapsuleActionButton(
            icon = Icons.AutoMirrored.Rounded.VolumeUp,
            contentDescription = stringResource(R.string.volume),
            enabled = true,
            containerColor = pillContainer,
            contentColor = pillContent,
            borderTint = primary,
            modifier = Modifier.size(width = 44.dp, height = 36.dp),
            iconSize = 20.dp,
            onClick = onOpenVolume,
        )

        if (emptyPlayer) {
            TonalCapsuleActionButton(
                icon = Icons.AutoMirrored.Rounded.QueueMusic,
                contentDescription = stringResource(R.string.local_music),
                enabled = true,
                containerColor = activeContainer,
                contentColor = activeContent,
                borderTint = primary,
                modifier = Modifier.size(width = 44.dp, height = 36.dp),
                iconSize = 20.dp,
                onClick = onOpenLibrary,
            )
        } else if (onOpenSoundEffect != null) {
            TonalCapsuleActionButton(
                icon = Icons.Rounded.GraphicEq,
                contentDescription = stringResource(R.string.sfx_title),
                enabled = true,
                containerColor = if (soundEffect.isActive) activeContainer else pillContainer,
                contentColor = if (soundEffect.isActive) activeContent else pillContent,
                borderTint = primary,
                modifier = Modifier.size(width = 44.dp, height = 36.dp),
                iconSize = 20.dp,
                onClick = onOpenSoundEffect,
            )
        } else {
            val highlighted = playback.playMode != WearPlayMode.ListOrder
            TonalCapsuleActionButton(
                icon = playModeIcon(playback.playMode),
                contentDescription = stringResource(playModeLabelRes(playback.playMode)),
                enabled = onPlaybackAction != null,
                containerColor = if (highlighted) activeContainer else pillContainer,
                contentColor = if (highlighted) activeContent else pillContent,
                borderTint = primary,
                modifier = Modifier.size(width = 44.dp, height = 36.dp),
                iconSize = 20.dp,
                onClick = { onPlaybackAction?.invoke(WearPlaybackAction.CyclePlayMode) },
            )
        }

        TonalCapsuleActionButton(
            icon = Icons.Rounded.MoreHoriz,
            contentDescription = stringResource(R.string.more_options),
            enabled = true,
            containerColor = pillContainer,
            contentColor = pillContent,
            borderTint = primary,
            modifier = Modifier.size(width = 44.dp, height = 36.dp),
            iconSize = 20.dp,
            onClick = onOpenMore,
        )
    }
}

@Composable
private fun TonalCapsuleActionButton(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean,
    containerColor: Color,
    contentColor: Color,
    borderTint: Color,
    modifier: Modifier,
    iconSize: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.92f else 1f, tween(90), label = "capsuleScale")
    val shape = RoundedCornerShape(50)
    val glassRim = remember(borderTint) {
        Brush.verticalGradient(
            colors = listOf(
                borderTint.copy(alpha = 0.48f),
                borderTint.copy(alpha = 0.15f),
            ),
        )
    }

    Box(
        modifier = modifier
            .scale(scale)
            .alpha(if (enabled) 1f else 0.38f)
            .clip(shape)
            .background(containerColor)
            .border(width = 0.85.dp, brush = glassRim, shape = shape)
            .semantics { this.contentDescription = contentDescription }
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(iconSize),
        )
    }
}
