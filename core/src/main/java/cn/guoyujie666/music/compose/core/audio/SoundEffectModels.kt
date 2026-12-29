package cn.guoyujie666.music.compose.core.audio

import kotlinx.serialization.Serializable

@Serializable
enum class SoundEffectPreset(val key: String) {
    Off("off"),
    Surround3D("surround_3d"),
    ClearVocal("clear_vocal"),
    DeepBass("deep_bass"),
    LiveHall("live_hall"),
    Acoustic("acoustic"),
    Acg("acg"),
    Custom("custom");

    companion object {
        fun fromKey(key: String?): SoundEffectPreset =
            entries.firstOrNull { it.key == key } ?: Off
    }
}

@Serializable
data class SoundEffectSettings(
    val enabled: Boolean = false,
    val preset: SoundEffectPreset = SoundEffectPreset.Off,
    val strength: Float = 0.78f,
    val smartAdaptive: Boolean = true,
    val customSurround: Float = 0.55f,
    val customVocal: Float = 0.35f,
    val customBass: Float = 0.30f,
    val customTreble: Float = 0.25f,
) {
    val isActive: Boolean
        get() = enabled && preset != SoundEffectPreset.Off

    fun withPreset(newPreset: SoundEffectPreset): SoundEffectSettings =
        if (newPreset == SoundEffectPreset.Off) {
            copy(enabled = false, preset = SoundEffectPreset.Off)
        } else {
            copy(enabled = true, preset = newPreset)
        }
}

/**
 * Resolved real-time DSP target parameters consumed by [LxAudioEffectProcessor].
 */
data class DspTargetProfile(
    val active: Boolean = false,
    val smartAdaptive: Boolean = true,
    // 6-band parametric EQ gains in dB: [60Hz, 165Hz, 420Hz, 1850Hz, 4300Hz, 10800Hz]
    val bandGainsDb: FloatArray = FloatArray(6),
    // Mid/Side stereo width multiplier (1.0 = neutral, >1.0 = wider, <1.0 = focused)
    val stereoWidth: Float = 1.0f,
    // Natural HRTF crossfeed + Haas spatialization depth (0..1)
    val spatial3D: Float = 0.0f,
    // Smooth binaural 3D orbit depth (0..1) for ear-wrapping spatial rotation
    val spatialOrbit: Float = 0.0f,
    // Early-reflection / hall reverb wet mix (0..0.45)
    val reverbWet: Float = 0.0f,
    // Reverb room decay (0.45..0.82)
    val reverbRoom: Float = 0.62f,
    // Mid-channel vocal focus boost (0..1)
    val vocalFocus: Float = 0.0f,
    // Sibilance de-esser sensitivity (0..1)
    val deEsser: Float = 0.0f,
    // Makeup gain in dB to keep perceived loudness consistent across presets
    val makeupGainDb: Float = 0.0f,
)

fun SoundEffectSettings.toDspProfile(): DspTargetProfile {
    if (!isActive) return DspTargetProfile(active = false)
    val s = strength.coerceIn(0f, 1f)
    if (s <= 0.01f) return DspTargetProfile(active = false)

    fun scaled(vararg db: Float): FloatArray = FloatArray(6) { i -> (db.getOrElse(i) { 0f }) * s }

    return when (preset) {
        SoundEffectPreset.Off -> DspTargetProfile(active = false)

        // 3D 环绕：明显耳外绕耳声场 + 双耳轻微旋转与头影滤波 + 低频单声道锚定 + 空气感早期反射
        SoundEffectPreset.Surround3D -> DspTargetProfile(
            active = true,
            smartAdaptive = smartAdaptive,
            bandGainsDb = scaled(2.5f, 1.0f, -1.6f, 1.2f, 2.5f, 3.4f),
            stereoWidth = 1.0f + 0.88f * s,
            spatial3D = 0.95f * s,
            spatialOrbit = 0.88f * s,
            reverbWet = 0.22f * s,
            reverbRoom = 0.70f,
            vocalFocus = 0.16f * s,
            deEsser = 0.28f * s,
            makeupGainDb = -0.9f * s,
        )

        // 清澈人声：去除中低频浑浊箱音 + Mid 通道人声聚焦 + 齿音柔化 + 空气细节
        SoundEffectPreset.ClearVocal -> DspTargetProfile(
            active = true,
            smartAdaptive = smartAdaptive,
            bandGainsDb = scaled(-1.2f, -1.0f, -3.2f, 4.6f, 3.8f, 2.2f),
            stereoWidth = 1.0f - 0.10f * s,
            spatial3D = 0.18f * s,
            spatialOrbit = 0.0f,
            reverbWet = 0.06f * s,
            reverbRoom = 0.52f,
            vocalFocus = 0.86f * s,
            deEsser = 0.62f * s,
            makeupGainDb = -1.0f * s,
        )

        // 澎湃低音：深潜弹性低频 + 防止中频被遮蔽 + 适度宽广度
        SoundEffectPreset.DeepBass -> DspTargetProfile(
            active = true,
            smartAdaptive = smartAdaptive,
            bandGainsDb = scaled(7.5f, 4.8f, -2.2f, 0.9f, 1.6f, 2.0f),
            stereoWidth = 1.0f + 0.26f * s,
            spatial3D = 0.30f * s,
            spatialOrbit = 0.0f,
            reverbWet = 0.08f * s,
            reverbRoom = 0.56f,
            vocalFocus = 0.14f * s,
            deEsser = 0.24f * s,
            makeupGainDb = -1.6f * s,
        )

        // 音乐现场：真实 Livehouse 纵深感 + 温润混响 + 饱满现场低频与临场感
        SoundEffectPreset.LiveHall -> DspTargetProfile(
            active = true,
            smartAdaptive = smartAdaptive,
            bandGainsDb = scaled(3.0f, 1.6f, -1.2f, 2.4f, 2.8f, 3.0f),
            stereoWidth = 1.0f + 0.58f * s,
            spatial3D = 0.72f * s,
            spatialOrbit = 0.24f * s,
            reverbWet = 0.30f * s,
            reverbRoom = 0.78f,
            vocalFocus = 0.22f * s,
            deEsser = 0.30f * s,
            makeupGainDb = -1.3f * s,
        )

        // 纯净原声：乐器分离度 + 温和通透高频 + 零浑浊
        SoundEffectPreset.Acoustic -> DspTargetProfile(
            active = true,
            smartAdaptive = smartAdaptive,
            bandGainsDb = scaled(1.4f, 0.5f, -1.8f, 1.8f, 2.6f, 3.2f),
            stereoWidth = 1.0f + 0.32f * s,
            spatial3D = 0.30f * s,
            spatialOrbit = 0.0f,
            reverbWet = 0.10f * s,
            reverbRoom = 0.58f,
            vocalFocus = 0.34f * s,
            deEsser = 0.30f * s,
            makeupGainDb = -0.6f * s,
        )

        // ACG / 电子：灵动瞬态 + 清亮人声与合成器高音 + 紧实鼓点
        SoundEffectPreset.Acg -> DspTargetProfile(
            active = true,
            smartAdaptive = smartAdaptive,
            bandGainsDb = scaled(4.6f, 2.0f, -2.4f, 2.8f, 3.8f, 4.2f),
            stereoWidth = 1.0f + 0.46f * s,
            spatial3D = 0.52f * s,
            spatialOrbit = 0.15f * s,
            reverbWet = 0.12f * s,
            reverbRoom = 0.60f,
            vocalFocus = 0.40f * s,
            deEsser = 0.55f * s,
            makeupGainDb = -1.6f * s,
        )

        // 自定义：将 4 个直观维度映射到完整 DSP 引擎
        SoundEffectPreset.Custom -> {
            val sur = customSurround.coerceIn(0f, 1f) * s
            val voc = customVocal.coerceIn(-1f, 1f) * s
            val bas = customBass.coerceIn(-1f, 1f) * s
            val trb = customTreble.coerceIn(-1f, 1f) * s
            DspTargetProfile(
                active = true,
                smartAdaptive = smartAdaptive,
                bandGainsDb = floatArrayOf(
                    bas * 6.5f,
                    bas * 3.8f - (voc.coerceAtLeast(0f) * 1.0f),
                    -1.6f * sur - (voc.coerceAtLeast(0f) * 2.2f),
                    voc * 4.5f,
                    voc * 2.8f + trb * 2.6f,
                    trb * 5.0f + sur * 1.2f,
                ),
                stereoWidth = (1.0f + sur * 0.80f - voc.coerceAtLeast(0f) * 0.08f).coerceIn(0.8f, 1.88f),
                spatial3D = sur * 0.95f,
                spatialOrbit = sur * 0.78f,
                reverbWet = sur * 0.22f,
                reverbRoom = 0.56f + sur * 0.18f,
                vocalFocus = voc.coerceAtLeast(0f) * 0.80f,
                deEsser = (0.20f + trb.coerceAtLeast(0f) * 0.35f + voc.coerceAtLeast(0f) * 0.25f).coerceIn(0f, 0.75f),
                makeupGainDb = -(bas.coerceAtLeast(0f) * 1.5f + voc.coerceAtLeast(0f) * 0.6f + sur * 0.7f),
            )
        }
    }
}
