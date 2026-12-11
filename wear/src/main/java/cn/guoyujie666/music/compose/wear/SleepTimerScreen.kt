package cn.guoyujie666.music.compose.wear

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.EdgeButtonSize
import androidx.wear.compose.material3.FilledTonalButton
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
import cn.guoyujie666.music.compose.core.player.SleepTimerState

private val sleepPresets = listOf(15, 30, 45, 60)

@Composable
internal fun SleepTimerScreen(
    playback: WearPlaybackState,
    onAction: ((WearPlaybackAction) -> Unit)?,
) {
    val listState = rememberTransformingLazyColumnState()
    val spec = rememberTransformationSpec()
    var selectedMinutes by remember(playback.sleepTimerDefaultMinutes) {
        mutableIntStateOf(playback.sleepTimerDefaultMinutes.coerceIn(5, 120))
    }
    var finishTrack by remember(playback.sleepTimerFinishTrack) {
        mutableStateOf(playback.sleepTimerFinishTrack)
    }

    val timerState = playback.sleepTimer
    val statusText = when (timerState) {
        SleepTimerState.Off -> stringResource(R.string.sleep_timer_off)
        SleepTimerState.WaitingForTrack -> stringResource(R.string.sleep_timer_waiting_track)
        is SleepTimerState.CountingDown -> stringResource(
            R.string.sleep_timer_remaining,
            formatSleepRemaining(timerState.remainingSeconds),
        )
    }

    ScreenScaffold(
        modifier = Modifier.testTag("wear-sleep-timer"),
        scrollState = listState,
        scrollIndicator = { CaptureAwareScrollIndicator(listState) },
        edgeButton = {
            EdgeButton(
                onClick = {
                    if (timerState.isActive) {
                        onAction?.invoke(WearPlaybackAction.CancelSleepTimer)
                    } else {
                        onAction?.invoke(WearPlaybackAction.StartSleepTimer(selectedMinutes, finishTrack))
                    }
                },
                enabled = onAction != null,
                buttonSize = EdgeButtonSize.Medium,
            ) {
                Text(
                    stringResource(if (timerState.isActive) R.string.sleep_timer_cancel else R.string.sleep_timer_start),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
    ) { padding ->
        TransformingLazyColumn(
            state = listState,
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
                ) { Text(stringResource(R.string.sleep_timer_title)) }
            }
            item {
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (timerState.isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                )
            }
            sleepPresets.forEach { preset ->
                item {
                    val selected = selectedMinutes == preset
                    FilledTonalButton(
                        onClick = { selectedMinutes = preset },
                        modifier = Modifier.fillMaxWidth()
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                            .transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                        colors = if (selected) ButtonDefaults.buttonColors() else ButtonDefaults.filledTonalButtonColors(),
                    ) { Text(stringResource(R.string.sleep_timer_minutes, preset)) }
                }
            }
            item {
                Text(
                    text = stringResource(R.string.sleep_timer_custom, selectedMinutes),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            item {
                Slider(
                    value = selectedMinutes,
                    onValueChange = { selectedMinutes = it },
                    valueProgression = 5..120 step 5,
                    segmented = false,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                )
            }
            item {
                SwitchButton(
                    checked = finishTrack,
                    onCheckedChange = { finishTrack = it },
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    label = { Text(stringResource(R.string.sleep_timer_finish_track), maxLines = 2, overflow = TextOverflow.Ellipsis) },
                )
            }
        }
    }
}
