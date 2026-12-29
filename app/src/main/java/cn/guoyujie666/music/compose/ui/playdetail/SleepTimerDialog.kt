package cn.guoyujie666.music.compose.ui.playdetail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import cn.guoyujie666.music.compose.ui.theme.AppAlertDialog as AlertDialog
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ToggleButton
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import cn.guoyujie666.music.compose.core.player.MAX_SLEEP_TIMER_MINUTES
import cn.guoyujie666.music.compose.core.player.SleepTimerState
import cn.guoyujie666.music.compose.core.player.parseSleepTimerMinutes
import cn.guoyujie666.music.compose.ui.home.viewmodel.PlayerViewModel
import cn.guoyujie666.music.compose.ui.i18n.t

private val timerPresets = listOf(5, 10, 15, 30, 45, 60)

@OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SleepTimerDialog(viewModel: PlayerViewModel, onDismiss: () -> Unit) {
    val timer by viewModel.sleepTimer.collectAsState()
    val preferences by viewModel.sleepTimerPreferences.collectAsState()
    var input by rememberSaveable { mutableStateOf<String?>(null) }
    var finishTrackOverride by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val minutesText = input ?: (preferences.minutes ?: 30).toString()
    val finishTrack = finishTrackOverride ?: preferences.finishCurrentTrack
    val minutes = parseSleepTimerMinutes(minutesText)
    val invalid = minutesText.isNotEmpty() && minutes == null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(t("sleep_timer")) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    sleepTimerStatus(timer),
                    color = if (timer.isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
                // Presets are single-choice: connected toggle buttons, three per row.
                Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
                    timerPresets.chunked(3).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
                            row.forEachIndexed { index, preset ->
                                ToggleButton(
                                    checked = minutes == preset,
                                    onCheckedChange = { input = preset.toString() },
                                    shapes = when (index) {
                                        0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                                        row.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                                        else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                                    },
                                    modifier = Modifier.weight(1f).semantics { role = Role.RadioButton },
                                    contentPadding = PaddingValues(horizontal = 8.dp),
                                ) { Text(t("sleep_timer_minutes", "n" to preset.toString()), maxLines = 1) }
                            }
                        }
                    }
                }
                OutlinedTextField(
                    value = minutesText,
                    onValueChange = { input = it.take(12) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(t("sleep_timer_custom")) },
                    supportingText = if (invalid) {
                        { Text(t("sleep_timer_range", "max" to MAX_SLEEP_TIMER_MINUTES.toString())) }
                    } else null,
                    isError = invalid,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
                Row(
                    modifier = Modifier.fillMaxWidth().toggleable(
                        value = finishTrack,
                        role = Role.Switch,
                        onValueChange = { finishTrackOverride = it }
                    ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(t("sleep_timer_finish_track"), modifier = Modifier.weight(1f))
                    Switch(checked = finishTrack, onCheckedChange = null)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = minutes != null,
                onClick = {
                    if (minutes != null && viewModel.startSleepTimer(minutes, finishTrack)) onDismiss()
                }
            ) { Text(t(if (timer.isActive) "sleep_timer_replace" else "sleep_timer_start")) }
        },
        dismissButton = if (timer.isActive) {
            {
                TextButton(onClick = {
                    viewModel.cancelSleepTimer()
                    onDismiss()
                }) { Text(t("sleep_timer_cancel")) }
            }
        } else null
    )
}

@Composable
internal fun sleepTimerStatus(timer: SleepTimerState): String = when (timer) {
    SleepTimerState.Off -> t("sleep_timer_off")
    SleepTimerState.WaitingForTrack -> t("sleep_timer_waiting")
    is SleepTimerState.CountingDown -> t("sleep_timer_countdown", "time" to formatSleepTimer(timer.remainingSeconds))
}

internal fun formatSleepTimer(seconds: Long): String {
    val hours = seconds / 3600
    val minutes = (seconds / 60 % 60).toString().padStart(2, '0')
    val remainder = (seconds % 60).toString().padStart(2, '0')
    return if (hours > 0) "$hours:$minutes:$remainder" else "$minutes:$remainder"
}
