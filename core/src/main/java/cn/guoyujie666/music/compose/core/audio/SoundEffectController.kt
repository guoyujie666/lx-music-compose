package cn.guoyujie666.music.compose.core.audio

import androidx.media3.common.util.UnstableApi
import cn.guoyujie666.music.compose.core.setting.SettingsManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Shared singleton controller managing real-time audio effects for both Phone and Wear OS.
 *
 * Holds the live [LxAudioEffectProcessor] attached to ExoPlayer's AudioSink and persists
 * settings through [SettingsManager].
 */
@UnstableApi
@Singleton
class SoundEffectController @Inject constructor(
    private val settingsManager: SettingsManager,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val audioProcessor: LxAudioEffectProcessor = LxAudioEffectProcessor()

    private val _settings = MutableStateFlow(SoundEffectSettings())
    val settings: StateFlow<SoundEffectSettings> = _settings.asStateFlow()

    init {
        scope.launch {
            settingsManager.settingsFlow
                .map { it.soundEffect }
                .distinctUntilChanged()
                .collect { persisted ->
                    _settings.value = persisted
                    audioProcessor.updateSettings(persisted)
                }
        }
    }

    fun update(transform: SoundEffectSettings.() -> SoundEffectSettings) {
        val updated = _settings.value.transform()
        _settings.value = updated
        // Apply immediately to live PCM pipeline for zero-latency UI response
        audioProcessor.updateSettings(updated)
        scope.launch {
            settingsManager.updateSoundEffect { updated }
        }
    }

    fun setEnabled(enabled: Boolean) {
        update {
            if (enabled && preset == SoundEffectPreset.Off) {
                copy(enabled = true, preset = SoundEffectPreset.Surround3D)
            } else {
                copy(enabled = enabled)
            }
        }
    }

    fun selectPreset(preset: SoundEffectPreset) {
        update { withPreset(preset) }
    }

    fun setStrength(strength: Float) {
        update { copy(strength = strength.coerceIn(0f, 1f)) }
    }

    fun setSmartAdaptive(enabled: Boolean) {
        update { copy(smartAdaptive = enabled) }
    }

    fun setCustomParams(
        surround: Float = _settings.value.customSurround,
        vocal: Float = _settings.value.customVocal,
        bass: Float = _settings.value.customBass,
        treble: Float = _settings.value.customTreble,
    ) {
        update {
            copy(
                enabled = true,
                preset = SoundEffectPreset.Custom,
                customSurround = surround.coerceIn(0f, 1f),
                customVocal = vocal.coerceIn(-1f, 1f),
                customBass = bass.coerceIn(-1f, 1f),
                customTreble = treble.coerceIn(-1f, 1f),
            )
        }
    }
}
