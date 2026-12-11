package cn.guoyujie666.music.compose.wear

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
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
import androidx.wear.compose.material3.Slider
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.SwitchButton
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import kotlin.math.roundToInt

private const val SEEK_STEPS = 20

@Composable
internal fun PlaybackSeekSpeedScreen(
    playback: WearPlaybackState,
    onAction: ((WearPlaybackAction) -> Unit)?,
) {
    val state = rememberTransformingLazyColumnState()
    val spec = rememberTransformationSpec()
    val canSeek = playback.currentTrack != null && playback.durationMs > 0L && onAction != null
    val currentSeekStep = if (canSeek) {
        ((playback.positionMs.toDouble() / playback.durationMs) * SEEK_STEPS).roundToInt().coerceIn(0, SEEK_STEPS)
    } else 0
    val speedStep = ((playback.playbackSpeed * 4f).roundToInt()).coerceIn(2, 8)

    ScreenScaffold(
        modifier = Modifier.testTag("wear-seek-speed"),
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
                ) { Text(stringResource(R.string.seek_speed_title)) }
            }
            item {
                val timeLabel = if (playback.durationMs > 0L) {
                    "${formatDurationMmSs(playback.positionMs)} / ${formatDurationMmSs(playback.durationMs)}"
                } else "--:-- / --:--"
                Text(
                    text = "${stringResource(R.string.seek_position)} · $timeLabel",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            item {
                Slider(
                    value = currentSeekStep,
                    onValueChange = { step ->
                        if (canSeek) {
                            val targetMs = (playback.durationMs * step.toLong()) / SEEK_STEPS
                            onAction.invoke(WearPlaybackAction.SeekTo(targetMs))
                        }
                    },
                    valueProgression = 0..SEEK_STEPS,
                    enabled = canSeek,
                    segmented = false,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                )
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    androidx.wear.compose.material3.FilledTonalIconButton(
                        onClick = { onAction?.invoke(WearPlaybackAction.SeekBy(-10_000L)) },
                        enabled = canSeek,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            Icons.Rounded.Replay10,
                            contentDescription = stringResource(R.string.seek_back_15),
                        )
                    }
                    androidx.wear.compose.material3.FilledTonalIconButton(
                        onClick = { onAction?.invoke(WearPlaybackAction.SeekBy(10_000L)) },
                        enabled = canSeek,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            Icons.Rounded.Forward10,
                            contentDescription = stringResource(R.string.seek_forward_15),
                        )
                    }
                }
            }
            item {
                Text(
                    text = "${stringResource(R.string.playback_speed)} · %.2fx".format(speedStep / 4f),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            item {
                Slider(
                    value = speedStep,
                    onValueChange = { step -> onAction?.invoke(WearPlaybackAction.SetSpeed(step / 4f)) },
                    valueProgression = 2..8,
                    enabled = onAction != null,
                    segmented = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                )
            }
            item {
                SwitchButton(
                    checked = playback.audioOffloadEnabled,
                    onCheckedChange = { enabled -> onAction?.invoke(WearPlaybackAction.SetAudioOffload(enabled)) },
                    enabled = onAction != null,
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    label = { Text(stringResource(R.string.audio_offload), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = { Text(stringResource(R.string.audio_offload_sub), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
        }
    }
}

internal fun formatDurationMmSs(ms: Long): String {
    val totalSec = (ms.coerceAtLeast(0L) / 1000L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return "%02d:%02d".format(mins, secs)
}
