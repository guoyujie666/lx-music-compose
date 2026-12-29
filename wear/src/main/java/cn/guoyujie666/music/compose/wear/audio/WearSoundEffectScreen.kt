package cn.guoyujie666.music.compose.wear.audio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ListHeaderDefaults
import androidx.wear.compose.material3.ListSubHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.RadioButton
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Slider
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.SwitchButton
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import cn.guoyujie666.music.compose.core.audio.SoundEffectPreset
import cn.guoyujie666.music.compose.core.audio.SoundEffectSettings
import cn.guoyujie666.music.compose.wear.CaptureAwareScrollIndicator
import cn.guoyujie666.music.compose.wear.R
import kotlin.math.roundToInt

internal fun soundEffectPresetLabelRes(preset: SoundEffectPreset): Int = when (preset) {
    SoundEffectPreset.Off -> R.string.sfx_preset_off
    SoundEffectPreset.Surround3D -> R.string.sfx_preset_surround_3d
    SoundEffectPreset.ClearVocal -> R.string.sfx_preset_clear_vocal
    SoundEffectPreset.DeepBass -> R.string.sfx_preset_deep_bass
    SoundEffectPreset.LiveHall -> R.string.sfx_preset_live_hall
    SoundEffectPreset.Acoustic -> R.string.sfx_preset_acoustic
    SoundEffectPreset.Acg -> R.string.sfx_preset_acg
    SoundEffectPreset.Custom -> R.string.sfx_preset_custom
}

internal fun soundEffectPresetDescRes(preset: SoundEffectPreset): Int = when (preset) {
    SoundEffectPreset.Off -> R.string.sfx_preset_off_desc
    SoundEffectPreset.Surround3D -> R.string.sfx_preset_surround_3d_desc
    SoundEffectPreset.ClearVocal -> R.string.sfx_preset_clear_vocal_desc
    SoundEffectPreset.DeepBass -> R.string.sfx_preset_deep_bass_desc
    SoundEffectPreset.LiveHall -> R.string.sfx_preset_live_hall_desc
    SoundEffectPreset.Acoustic -> R.string.sfx_preset_acoustic_desc
    SoundEffectPreset.Acg -> R.string.sfx_preset_acg_desc
    SoundEffectPreset.Custom -> R.string.sfx_preset_custom_desc
}

@Composable
internal fun WearSoundEffectScreen(
    settings: SoundEffectSettings,
    onToggleEnabled: (Boolean) -> Unit,
    onSelectPreset: (SoundEffectPreset) -> Unit,
    onStrengthChange: (Float) -> Unit,
    onToggleSmartAdaptive: (Boolean) -> Unit,
    onCustomParamsChange: (surround: Float, vocal: Float, bass: Float, treble: Float) -> Unit,
) {
    val state = rememberTransformingLazyColumnState()
    val spec = rememberTransformationSpec()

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
                ) { Text(stringResource(R.string.sfx_title)) }
            }
            item {
                SwitchButton(
                    checked = settings.isActive,
                    onCheckedChange = onToggleEnabled,
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    label = { Text(stringResource(R.string.sfx_enable), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = {
                        Text(
                            stringResource(soundEffectPresetLabelRes(if (settings.isActive) settings.preset else SoundEffectPreset.Off)),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }
            item {
                SwitchButton(
                    checked = settings.smartAdaptive,
                    onCheckedChange = onToggleSmartAdaptive,
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    label = { Text(stringResource(R.string.sfx_smart_adaptive), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = { Text(stringResource(R.string.sfx_smart_adaptive_desc), maxLines = 2, overflow = TextOverflow.Ellipsis) },
                )
            }
            if (settings.isActive) {
                item {
                    ListSubHeader(
                        modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                    ) {
                        Text(stringResource(R.string.sfx_strength_value, (settings.strength * 100).roundToInt()))
                    }
                }
                item {
                    Slider(
                        value = (settings.strength * 10f).roundToInt().coerceIn(1, 10),
                        onValueChange = { onStrengthChange(it / 10f) },
                        valueProgression = 1..10,
                        segmented = true,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp),
                    )
                }
            }
            item {
                ListSubHeader(
                    modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                ) { Text(stringResource(R.string.sfx_presets_header)) }
            }
            items(SoundEffectPreset.entries, key = { it.key }) { preset ->
                val selected = if (preset == SoundEffectPreset.Off) !settings.isActive else (settings.isActive && settings.preset == preset)
                RadioButton(
                    selected = selected,
                    onSelect = { onSelectPreset(preset) },
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    label = { Text(stringResource(soundEffectPresetLabelRes(preset)), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = { Text(stringResource(soundEffectPresetDescRes(preset)), maxLines = 2, overflow = TextOverflow.Ellipsis) },
                )
            }
            if (settings.isActive && settings.preset == SoundEffectPreset.Custom) {
                item {
                    ListSubHeader(
                        modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                    ) { Text(stringResource(R.string.sfx_custom_surround, (settings.customSurround * 100).roundToInt())) }
                }
                item {
                    Slider(
                        value = (settings.customSurround * 10f).roundToInt().coerceIn(0, 10),
                        onValueChange = { onCustomParamsChange(it / 10f, settings.customVocal, settings.customBass, settings.customTreble) },
                        valueProgression = 0..10,
                        segmented = true,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp),
                    )
                }
                item {
                    ListSubHeader(
                        modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                    ) { Text(stringResource(R.string.sfx_custom_vocal, (settings.customVocal * 100).roundToInt())) }
                }
                item {
                    Slider(
                        value = (settings.customVocal * 5f).roundToInt().coerceIn(-5, 5),
                        onValueChange = { onCustomParamsChange(settings.customSurround, it / 5f, settings.customBass, settings.customTreble) },
                        valueProgression = -5..5,
                        segmented = true,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp),
                    )
                }
                item {
                    ListSubHeader(
                        modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                    ) { Text(stringResource(R.string.sfx_custom_bass, (settings.customBass * 100).roundToInt())) }
                }
                item {
                    Slider(
                        value = (settings.customBass * 5f).roundToInt().coerceIn(-5, 5),
                        onValueChange = { onCustomParamsChange(settings.customSurround, settings.customVocal, it / 5f, settings.customTreble) },
                        valueProgression = -5..5,
                        segmented = true,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp),
                    )
                }
                item {
                    ListSubHeader(
                        modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                    ) { Text(stringResource(R.string.sfx_custom_treble, (settings.customTreble * 100).roundToInt())) }
                }
                item {
                    Slider(
                        value = (settings.customTreble * 5f).roundToInt().coerceIn(-5, 5),
                        onValueChange = { onCustomParamsChange(settings.customSurround, settings.customVocal, settings.customBass, it / 5f) },
                        valueProgression = -5..5,
                        segmented = true,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp),
                    )
                }
            }
            item {
                Text(
                    text = stringResource(R.string.sfx_engine_hint),
                    style = MaterialTheme.typography.bodyExtraSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 24.dp),
                )
            }
        }
    }
}
