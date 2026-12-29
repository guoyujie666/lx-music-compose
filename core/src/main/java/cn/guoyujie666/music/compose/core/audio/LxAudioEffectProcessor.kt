package cn.guoyujie666.music.compose.core.audio

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Cross-device software PCM DSP AudioProcessor for ExoPlayer (Phone & Wear OS).
 *
 * Unlike system `android.media.audiofx.*` (often missing or bypassed on Wear OS),
 * this processor runs directly inside Media3's audio sink on decoded PCM frames,
 * guaranteeing audible, musical, low-latency enhancement on every speaker and headset.
 *
 * Signal chain (per stereo frame, 32-bit float internal precision):
 * 1. Smooth block parameter interpolation (zero zipper noise / zero clicks on preset change)
 * 2. Smart Adaptive energy detector (Low / Vocal-Mid / Sibilance-High RMS envelopes)
 * 3. 6-band double-precision Biquad parametric EQ (60, 165, 420, 1850, 4300, 10800 Hz)
 * 4. Mono-bass crossover (<180Hz stays anchored in center) + Mid/Side stereo width & vocal focus
 * 5. Natural HRTF crossfeed with Haas ITD (~0.45ms) & head-shadow low-pass
 * 6. Ultra-lightweight 4-comb + 2-allpass damped early-reflection reverb (Wear CPU friendly)
 * 7. Adaptive loudness makeup + soft-knee peak limiter (prevents digital clipping)
 */
@UnstableApi
class LxAudioEffectProcessor : BaseAudioProcessor() {

    @Volatile
    private var targetProfile: DspTargetProfile = DspTargetProfile(active = false)

    private var sampleRate = 48_000
    private var channelCount = 2
    private var isFloatPcm = false

    // Smoothed runtime parameters
    private val smoothBandDb = FloatArray(6)
    private var smoothWidth = 1.0f
    private var smoothSpatial = 0.0f
    private var smoothSpatialOrbit = 0.0f
    private var smoothReverbWet = 0.0f
    private var smoothReverbRoom = 0.62f
    private var smoothVocalFocus = 0.0f
    private var smoothDeEsser = 0.0f
    private var smoothMakeupLinear = 1.0f

    // 6-band stereo Biquad filters
    private val eqBands = Array(6) { StereoBiquad() }
    // 30Hz 2nd-order Butterworth sub-sonic protection HPF (protects Wear OS speakers & BT codecs)
    private val subsonicHpf = StereoBiquad()
    // Psychoacoustic warm bass harmonic exciter low-pass state (~220Hz)
    private var bassHarmonicLp = 0.0f
    private var bassHarmonicCoeff = 0.028f
    // Zero-GC per-frame output registers (avoids 48k Pair<Float,Float> allocations/sec on Wear OS)
    private var frameOutL = 0.0f
    private var frameOutR = 0.0f

    // Smart adaptive sidechain filters & RMS envelopes
    private var lowEnv = 0.0f
    private var midEnv = 0.0f
    private var highEnv = 0.0f
    private var lowLpL = 0.0f
    private var lowLpR = 0.0f
    private var midLpL = 0.0f
    private var midLpR = 0.0f
    private var highLpL = 0.0f
    private var highLpR = 0.0f
    private var lowCoeff = 0.02f
    private var midCoeff = 0.35f
    private var highCoeff = 0.55f
    private var envAttack = 0.002f
    private var envRelease = 0.0002f

    // Vocal-band Mid focus filter & dynamic de-esser state
    private val vocalMidBiquad = MonoBiquad()
    private val deEssHighBiquadL = MonoBiquad()
    private val deEssHighBiquadR = MonoBiquad()

    // Mono-bass crossover state (180Hz one-pole)
    private var bassSplitL = 0.0f
    private var bassSplitR = 0.0f
    private var bassSplitCoeff = 0.023f

    // Phase-decorrelated 3D spatializer (1st-order allpass + head-shadow crossfeed, zero comb notches)
    private var spatialApPrevIn = 0.0f
    private var spatialApPrevOut = 0.0f
    private var spatialApCoeff = 0.62f
    private var crossLpL = 0.0f
    private var crossLpR = 0.0f
    private var crossLpCoeff = 0.28f
    // Binaural 3D ear-wrapping orbit state (low-CPU block-updated LFO + Haas ITD + far-ear head-shadow)
    private var orbitPhaseRad = 0.0
    private var orbitPanTarget = 0.0f
    private var orbitPanSmooth = 0.0f
    private var orbitFrontTarget = 1.0f
    private var orbitFrontSmooth = 1.0f
    private var headShadowLpL = 0.0f
    private var headShadowLpR = 0.0f
    private var headShadowCoeff = 0.20f
    // Rear-hemisphere pinna shadowing (~4.2kHz LPF) for true 360° front-to-back localization
    private var rearPinnaLpL = 0.0f
    private var rearPinnaLpR = 0.0f
    private var rearPinnaCoeff = 0.42f
    // Pre-allocated fractional Woodworth ITD delay ring buffer (64 samples, zero GC)
    private val itdBufL = FloatArray(ITD_RING_SIZE)
    private val itdBufR = FloatArray(ITD_RING_SIZE)
    private var itdWriteIdx = 0
    private var maxItdSamples = 24.0f
    private var haasBufL = FloatArray(32)
    private var haasBufR = FloatArray(32)
    private var haasWriteIdx = 0
    private var haasDelaySamples = 18

    // Gentle RMS loudness stabilizer (prevents sudden loudness swings without pumping)
    private var outRmsSq = 0.0f
    private var rmsSmoothCoeff = 0.0001f

    // Lightweight Schroeder/Freeverb early reflections (4 combs + 2 allpasses per channel)
    private var combsL = Array(4) { CombFilter(1600) }
    private var combsR = Array(4) { CombFilter(1650) }
    private var allpassL = Array(2) { AllpassFilter(512) }
    private var allpassR = Array(2) { AllpassFilter(540) }

    // Soft-knee peak limiter envelope
    private var limiterGain = 1.0f
    private var limiterAttack = 0.04f
    private var limiterRelease = 0.0005f
    private var limiterSlowRelease = 0.00025f

    private var samplesSinceControlUpdate = CONTROL_BLOCK_SAMPLES

    fun updateProfile(profile: DspTargetProfile) {
        targetProfile = profile
    }

    fun updateSettings(settings: SoundEffectSettings) {
        targetProfile = settings.toDspProfile()
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val encoding = inputAudioFormat.encoding
        if (encoding != C.ENCODING_PCM_16BIT && encoding != C.ENCODING_PCM_FLOAT) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        if (inputAudioFormat.channelCount !in 1..2 || inputAudioFormat.sampleRate <= 0) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        sampleRate = inputAudioFormat.sampleRate
        channelCount = inputAudioFormat.channelCount
        isFloatPcm = encoding == C.ENCODING_PCM_FLOAT
        configureSampleRateDependentState(sampleRate)
        return inputAudioFormat
    }

    override fun isActive(): Boolean {
        // Stay active whenever format is valid so toggling presets takes effect instantaneously
        // without tearing down / reconfiguring the AudioTrack.
        return super.isActive()
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        val profile = targetProfile
        // Bit-exact zero-overhead passthrough when disabled and fully settled
        if (!profile.active && isSettledNeutral()) {
            val out = replaceOutputBuffer(remaining)
            out.put(inputBuffer)
            out.flip()
            return
        }

        val out = replaceOutputBuffer(remaining)
        if (isFloatPcm) {
            processFloatBuffer(inputBuffer, out, profile)
        } else {
            processPcm16Buffer(inputBuffer, out, profile)
        }
        out.flip()
    }

    override fun onFlush() {
        resetDspState()
    }

    override fun onReset() {
        resetDspState()
    }

    private fun isSettledNeutral(): Boolean {
        if (abs(smoothWidth - 1.0f) > 0.002f) return false
        if (smoothSpatial > 0.002f || smoothSpatialOrbit > 0.002f || smoothReverbWet > 0.002f || smoothVocalFocus > 0.002f) return false
        for (g in smoothBandDb) if (abs(g) > 0.02f) return false
        return abs(smoothMakeupLinear - 1.0f) <= 0.002f
    }

    private fun processFloatBuffer(input: ByteBuffer, output: ByteBuffer, profile: DspTargetProfile) {
        if (channelCount == 2) {
            while (input.remaining() >= 8) {
                if (samplesSinceControlUpdate >= CONTROL_BLOCK_SAMPLES) {
                    updateControlParameters(profile)
                    samplesSinceControlUpdate = 0
                }
                val inL = input.float
                val inR = input.float
                processStereoFrameInPlace(inL, inR)
                output.putFloat(frameOutL)
                output.putFloat(frameOutR)
                samplesSinceControlUpdate++
            }
        } else {
            while (input.remaining() >= 4) {
                if (samplesSinceControlUpdate >= CONTROL_BLOCK_SAMPLES) {
                    updateControlParameters(profile)
                    samplesSinceControlUpdate = 0
                }
                val s = input.float
                processStereoFrameInPlace(s, s)
                output.putFloat(0.5f * (frameOutL + frameOutR))
                samplesSinceControlUpdate++
            }
        }
    }

    private fun processPcm16Buffer(input: ByteBuffer, output: ByteBuffer, profile: DspTargetProfile) {
        if (channelCount == 2) {
            while (input.remaining() >= 4) {
                if (samplesSinceControlUpdate >= CONTROL_BLOCK_SAMPLES) {
                    updateControlParameters(profile)
                    samplesSinceControlUpdate = 0
                }
                val inL = input.short / 32768.0f
                val inR = input.short / 32768.0f
                processStereoFrameInPlace(inL, inR)
                output.putShort(floatToPcm16(frameOutL))
                output.putShort(floatToPcm16(frameOutR))
                samplesSinceControlUpdate++
            }
        } else {
            while (input.remaining() >= 2) {
                if (samplesSinceControlUpdate >= CONTROL_BLOCK_SAMPLES) {
                    updateControlParameters(profile)
                    samplesSinceControlUpdate = 0
                }
                val s = input.short / 32768.0f
                processStereoFrameInPlace(s, s)
                output.putShort(floatToPcm16(0.5f * (frameOutL + frameOutR)))
                samplesSinceControlUpdate++
            }
        }
    }

    /**
     * Core per-frame stereo DSP chain. Exposed internally for deterministic unit testing.
     */
    internal fun processStereoFrame(rawL: Float, rawR: Float): Pair<Float, Float> {
        processStereoFrameInPlace(rawL, rawR)
        return frameOutL to frameOutR
    }

    private fun processStereoFrameInPlace(rawL: Float, rawR: Float) {
        var l = if (rawL.isFinite()) rawL else 0f
        var r = if (rawR.isFinite()) rawR else 0f

        // 0. Sub-sonic 30Hz Butterworth HPF: removes DC & sub-audible rumble for cleaner Wear speakers/BT
        l = subsonicHpf.processL(l)
        r = subsonicHpf.processR(r)

        // 1. Sidechain energy sensing (Low / Vocal Mid / Sibilance High)
        val mono = 0.5f * (l + r)
        lowLpL += lowCoeff * (l - lowLpL)
        lowLpR += lowCoeff * (r - lowLpR)
        midLpL += midCoeff * (l - midLpL)
        midLpR += midCoeff * (r - midLpR)
        highLpL += highCoeff * (l - highLpL)
        highLpR += highCoeff * (r - highLpR)

        val lowMag = abs(0.5f * (lowLpL + lowLpR))
        val midMag = abs(0.5f * ((midLpL - lowLpL) + (midLpR - lowLpR)))
        val highMag = abs(0.5f * ((l - highLpL) + (r - highLpR)))

        lowEnv += (if (lowMag > lowEnv) envAttack else envRelease) * (lowMag - lowEnv)
        midEnv += (if (midMag > midEnv) envAttack else envRelease) * (midMag - midEnv)
        highEnv += (if (highMag > highEnv) envAttack else envRelease) * (highMag - highEnv)

        // 2. 6-band Parametric EQ
        for (band in eqBands) {
            val outL = band.processL(l)
            val outR = band.processR(r)
            l = outL
            r = outR
        }

        // 3. Dynamic De-esser (gently tames harsh 6.5kHz sibilance when high energy spikes)
        if (smoothDeEsser > 0.02f) {
            val sibL = deEssHighBiquadL.process(l)
            val sibR = deEssHighBiquadR.process(r)
            val excess = (highEnv - 0.14f).coerceIn(0f, 0.35f) / 0.35f
            val reduction = (excess * smoothDeEsser * 0.45f).coerceIn(0f, 0.42f)
            l -= sibL * reduction
            r -= sibR * reduction
        }

        // 4. Mono-bass split + Mid/Side stereo field + Vocal Mid focus
        bassSplitL += bassSplitCoeff * (l - bassSplitL)
        bassSplitR += bassSplitCoeff * (r - bassSplitR)
        val monoBass = 0.5f * (bassSplitL + bassSplitR)
        val hiL = l - bassSplitL
        val hiR = r - bassSplitR

        // Psychoacoustic warm bass harmonic exciter (perceivable tight bass on small TWS & watch speakers)
        var enrichedBass = monoBass
        val bassBoostAmt = ((smoothBandDb[0] - 1.5f) / 6.0f).coerceIn(0f, 1f)
        if (bassBoostAmt > 0.02f) {
            val saturated = tanh((monoBass * 2.1f).toDouble()).toFloat() - monoBass * 0.85f
            bassHarmonicLp += bassHarmonicCoeff * (saturated - bassHarmonicLp)
            enrichedBass += bassHarmonicLp * (bassBoostAmt * 0.16f)
        }

        var mid = 0.5f * (hiL + hiR)
        var side = 0.5f * (hiL - hiR)

        // Clear vocal: focus centered vocal band & gently relax side accompaniment
        if (smoothVocalFocus > 0.01f) {
            val vocalBand = vocalMidBiquad.process(mid)
            // Adaptive attenuation if vocal is already very hot
            val vocalHeadroom = (1.0f - (midEnv * 1.4f)).coerceIn(0.42f, 1.0f)
            mid += vocalBand * (smoothVocalFocus * 0.42f * vocalHeadroom)
            side *= (1.0f - smoothVocalFocus * 0.18f)
        }

        side *= smoothWidth
        l = enrichedBass + (mid + side)
        r = enrichedBass + (mid - side)

        // 5. Out-of-head 3D binaural spatializer:
        //    - Flat-magnitude allpass decorrelation + short Haas ITD early cue
        //    - Optional smooth binaural ear-wrapping orbit (constant-power ILD + far-ear head-shadow LPF)
        //    Sub-bass (<175Hz) stays mono-anchored so low-end never drifts.
        if (smoothSpatial > 0.01f || smoothSpatialOrbit > 0.01f) {
            val apOut = -spatialApCoeff * side + spatialApPrevIn + spatialApCoeff * spatialApPrevOut
            spatialApPrevIn = side
            spatialApPrevOut = apOut

            crossLpL += crossLpCoeff * (hiR - crossLpL)
            crossLpR += crossLpCoeff * (hiL - crossLpR)

            val bufLen = haasBufL.size
            val readIdx = (haasWriteIdx - haasDelaySamples + bufLen) % bufLen
            val delayedL = haasBufL[readIdx]
            val delayedR = haasBufR[readIdx]
            haasBufL[haasWriteIdx] = hiL
            haasBufR[haasWriteIdx] = hiR
            haasWriteIdx = (haasWriteIdx + 1) % bufLen

            val sideAir = smoothSpatial * 0.34f
            val crossAmt = smoothSpatial * 0.09f
            val haasAmt = smoothSpatial * 0.14f
            var spL = (l - enrichedBass) + apOut * sideAir + crossLpL * crossAmt + delayedR * haasAmt
            var spR = (r - enrichedBass) - apOut * sideAir + crossLpR * crossAmt + delayedL * haasAmt

            if (smoothSpatialOrbit > 0.01f) {
                orbitPanSmooth += 0.0035f * (orbitPanTarget - orbitPanSmooth)
                orbitFrontSmooth += 0.0035f * (orbitFrontTarget - orbitFrontSmooth)

                // Fractional Woodworth dynamic ITD: sound reaches the far ear slightly later (~0..0.55ms)
                itdBufL[itdWriteIdx] = spL
                itdBufR[itdWriteIdx] = spR
                // Constant-power ear-wrapping pan (±0.38 max -> ~±3.4dB ILD, never collapses one ear)
                val pan = (orbitPanSmooth * smoothSpatialOrbit * 0.38f).coerceIn(-0.40f, 0.40f)
                val delayL = (pan.coerceAtLeast(0f) / 0.40f) * maxItdSamples * smoothSpatialOrbit
                val delayR = ((-pan).coerceAtLeast(0f) / 0.40f) * maxItdSamples * smoothSpatialOrbit
                val itdL = readFractionalRing(itdBufL, itdWriteIdx, delayL)
                val itdR = readFractionalRing(itdBufR, itdWriteIdx, delayR)
                itdWriteIdx = (itdWriteIdx + 1) and ITD_RING_MASK

                val rawGainL = 1.0f - pan
                val rawGainR = 1.0f + pan
                val norm = 1.0f / sqrt(0.5f * (rawGainL * rawGainL + rawGainR * rawGainR))

                headShadowLpL += headShadowCoeff * (itdL - headShadowLpL)
                headShadowLpR += headShadowCoeff * (itdR - headShadowLpR)
                // Apply gentle head-shadow low-pass on the "far" ear for realistic binaural wrapping
                val shadowL = pan.coerceAtLeast(0f) * 1.15f
                val shadowR = (-pan).coerceAtLeast(0f) * 1.15f
                var shadedL = itdL * (1.0f - shadowL) + headShadowLpL * shadowL
                var shadedR = itdR * (1.0f - shadowR) + headShadowLpR * shadowR

                // Rear-hemisphere pinna cue (cos(theta) < 0): subtle outer-ear HF softening for true 360° depth
                val rearCue = ((-orbitFrontSmooth).coerceIn(0f, 1f)) * smoothSpatialOrbit
                if (rearCue > 0.005f) {
                    rearPinnaLpL += rearPinnaCoeff * (shadedL - rearPinnaLpL)
                    rearPinnaLpR += rearPinnaCoeff * (shadedR - rearPinnaLpR)
                    val pinnaMix = (rearCue * 0.30f).coerceIn(0f, 0.32f)
                    shadedL = shadedL * (1.0f - pinnaMix) + rearPinnaLpL * pinnaMix
                    shadedR = shadedR * (1.0f - pinnaMix) + rearPinnaLpR * pinnaMix
                }

                spL = shadedL * rawGainL * norm
                spR = shadedR * rawGainR * norm
            }

            l = enrichedBass + spL
            r = enrichedBass + spR
        }

        // 6. Lightweight damped early-reflection reverb (4 combs + 2 allpasses)
        if (smoothReverbWet > 0.005f) {
            val rearAmbienceBoost = 1.0f + ((-orbitFrontSmooth).coerceIn(0f, 1f) * smoothSpatialOrbit * 0.18f)
            val revInL = (hiL * 0.65f + mono * 0.15f) * 0.35f * rearAmbienceBoost
            val revInR = (hiR * 0.65f + mono * 0.15f) * 0.35f * rearAmbienceBoost
            var wetL = 0f
            var wetR = 0f
            for (i in 0 until 4) {
                wetL += combsL[i].process(revInL, smoothReverbRoom, REVERB_DAMP)
                wetR += combsR[i].process(revInR, smoothReverbRoom, REVERB_DAMP)
            }
            for (i in 0 until 2) {
                wetL = allpassL[i].process(wetL)
                wetR = allpassR[i].process(wetR)
            }
            val dry = 1.0f - smoothReverbWet * 0.25f
            l = l * dry + wetL * smoothReverbWet
            r = r * dry + wetR * smoothReverbWet
        }

        // 7. Adaptive loudness makeup, gentle RMS stabilizer & soft-knee true-peak limiter
        l *= smoothMakeupLinear
        r *= smoothMakeupLinear

        val instSq = 0.5f * (l * l + r * r)
        outRmsSq += rmsSmoothCoeff * (instSq - outRmsSq)
        val rmsLevel = sqrt(outRmsSq.coerceAtLeast(0f))
        if (rmsLevel > RMS_CEILING) {
            val rmsTrim = (RMS_CEILING / rmsLevel).coerceIn(0.66f, 1.0f)
            l *= rmsTrim
            r *= rmsTrim
        }

        val peak = max(abs(l), abs(r))
        val desiredGain = if (peak > LIMITER_THRESHOLD) LIMITER_THRESHOLD / peak else 1.0f
        // Program-dependent dual-stage release: snappy on brief transients, smooth on sustained loud passages
        val releaseCoeff = if (limiterGain < 0.82f) limiterSlowRelease else limiterRelease
        val coeff = if (desiredGain < limiterGain) limiterAttack else releaseCoeff
        limiterGain += coeff * (desiredGain - limiterGain)

        l = softClip(l * limiterGain)
        r = softClip(r * limiterGain)

        frameOutL = l
        frameOutR = r
    }

    private fun updateControlParameters(profile: DspTargetProfile) {
        // Block smoothing factor (~18ms time constant)
        val blockSec = CONTROL_BLOCK_SAMPLES.toFloat() / sampleRate.toFloat()
        val alpha = (1.0f - exp(-blockSec / 0.018f)).coerceIn(0.05f, 0.5f)

        val active = profile.active
        // Golden-standard multi-band smart adaptive balance:
        // - Tames over-hot bass/vocals/sibilance on loud modern masters
        // - Gently fills thin lows or dull highs on older/quiet recordings without boosting noise floor
        val avgEnv = (lowEnv + midEnv + highEnv) / 3.0f
        val hasSignal = avgEnv > 0.015f
        val bassAdapt = if (active && profile.smartAdaptive) {
            (1.0f - ((lowEnv - 0.16f).coerceAtLeast(0f) * 1.4f)).coerceIn(0.62f, 1.12f)
        } else 1.0f
        val vocalAdapt = if (active && profile.smartAdaptive) {
            (1.0f - ((midEnv - 0.16f).coerceAtLeast(0f) * 1.3f)).coerceIn(0.62f, 1.10f)
        } else 1.0f
        val trebleAdapt = if (active && profile.smartAdaptive) {
            (1.0f - ((highEnv - 0.10f).coerceAtLeast(0f) * 1.8f)).coerceIn(0.50f, 1.08f)
        } else 1.0f
        val lowBalanceDb = if (active && profile.smartAdaptive && hasSignal) {
            val deficit = ((avgEnv * 0.85f) - lowEnv).coerceAtLeast(0f)
            (deficit * 8.0f).coerceIn(0f, 1.2f)
        } else 0f
        val highBalanceDb = if (active && profile.smartAdaptive && hasSignal) {
            val deficit = ((avgEnv * 0.55f) - highEnv).coerceAtLeast(0f)
            (deficit * 10.0f).coerceIn(0f, 1.1f)
        } else 0f

        var eqChanged = false
        for (i in 0 until 6) {
            val rawTarget = if (active) profile.bandGainsDb[i] else 0f
            val adaptedTarget = when (i) {
                0 -> (if (rawTarget > 0f) rawTarget * bassAdapt else rawTarget) + lowBalanceDb
                1 -> if (rawTarget > 0f) rawTarget * bassAdapt else rawTarget
                3, 4 -> if (rawTarget > 0f) rawTarget * vocalAdapt else rawTarget
                5 -> (if (rawTarget > 0f) rawTarget * trebleAdapt else rawTarget) + highBalanceDb
                else -> rawTarget
            }
            val next = smoothBandDb[i] + alpha * (adaptedTarget - smoothBandDb[i])
            if (abs(next - smoothBandDb[i]) > 0.01f) {
                smoothBandDb[i] = next
                eqChanged = true
            }
        }
        if (eqChanged) {
            recomputeEqCoefficients()
        }

        val targetWidth = if (active) profile.stereoWidth else 1.0f
        val targetSpatial = if (active) profile.spatial3D else 0.0f
        val targetSpatialOrbit = if (active) profile.spatialOrbit else 0.0f
        val targetReverbWet = if (active) profile.reverbWet else 0.0f
        val targetReverbRoom = if (active) profile.reverbRoom else 0.62f
        val targetVocal = if (active) profile.vocalFocus else 0.0f
        val targetDeEss = if (active) profile.deEsser else 0.0f
        val targetMakeup = if (active) dbToLinear(profile.makeupGainDb) else 1.0f

        smoothWidth += alpha * (targetWidth - smoothWidth)
        smoothSpatial += alpha * (targetSpatial - smoothSpatial)
        smoothSpatialOrbit += alpha * (targetSpatialOrbit - smoothSpatialOrbit)
        smoothReverbWet += alpha * (targetReverbWet - smoothReverbWet)
        smoothReverbRoom += alpha * (targetReverbRoom - smoothReverbRoom)
        smoothVocalFocus += alpha * (targetVocal - smoothVocalFocus)
        smoothDeEsser += alpha * (targetDeEss - smoothDeEsser)
        smoothMakeupLinear += alpha * (targetMakeup - smoothMakeupLinear)

        if (smoothSpatialOrbit > 0.005f) {
            // ~0.12 Hz silky 360° orbit (~8.3s per rotation), computed once per 64-sample control block
            orbitPhaseRad += 2.0 * PI * ORBIT_LFO_HZ * blockSec
            if (orbitPhaseRad >= 2.0 * PI) orbitPhaseRad -= 2.0 * PI
            orbitPanTarget = sin(orbitPhaseRad).toFloat()
            orbitFrontTarget = cos(orbitPhaseRad).toFloat()
        } else {
            orbitPanTarget = 0.0f
            orbitFrontTarget = 1.0f
        }
    }

    private fun configureSampleRateDependentState(sr: Int) {
        val fs = sr.toDouble()
        lowCoeff = (1.0 - exp(-2.0 * PI * 180.0 / fs)).toFloat()
        midCoeff = (1.0 - exp(-2.0 * PI * 3400.0 / fs)).toFloat()
        highCoeff = (1.0 - exp(-2.0 * PI * 6000.0 / fs)).toFloat()
        bassSplitCoeff = (1.0 - exp(-2.0 * PI * 175.0 / fs)).toFloat()
        bassHarmonicCoeff = (1.0 - exp(-2.0 * PI * 220.0 / fs)).toFloat()
        crossLpCoeff = (1.0 - exp(-2.0 * PI * 1800.0 / fs)).toFloat()
        headShadowCoeff = (1.0 - exp(-2.0 * PI * 2400.0 / fs)).toFloat()
        rearPinnaCoeff = (1.0 - exp(-2.0 * PI * 4200.0 / fs)).toFloat()
        maxItdSamples = (0.00055 * fs).toFloat().coerceIn(8f, 36f)
        rmsSmoothCoeff = (1.0 - exp(-1.0 / (0.280 * fs))).toFloat()
        haasDelaySamples = (0.00042 * fs).toInt().coerceIn(8, 28)
        haasBufL = FloatArray(haasDelaySamples + 4)
        haasBufR = FloatArray(haasDelaySamples + 4)

        envAttack = (1.0 - exp(-1.0 / (0.015 * fs))).toFloat()
        envRelease = (1.0 - exp(-1.0 / (0.220 * fs))).toFloat()
        limiterAttack = (1.0 - exp(-1.0 / (0.00035 * fs))).toFloat()
        limiterRelease = (1.0 - exp(-1.0 / (0.085 * fs))).toFloat()
        limiterSlowRelease = (1.0 - exp(-1.0 / (0.180 * fs))).toFloat()

        // 1st-order allpass phase pivot around 900Hz for smooth stereo decorrelation
        val tanPivot = kotlin.math.tan(PI * 900.0 / fs)
        spatialApCoeff = ((tanPivot - 1.0) / (tanPivot + 1.0)).toFloat().coerceIn(-0.92f, 0.92f)

        // Scale prime Freeverb-inspired delay lengths to current sample rate
        val scale = sr / 44100.0
        val combBase = intArrayOf(1116, 1188, 1277, 1356)
        val apBase = intArrayOf(225, 341)
        combsL = Array(4) { i -> CombFilter((combBase[i] * scale).toInt().coerceAtLeast(64)) }
        combsR = Array(4) { i -> CombFilter(((combBase[i] + 23) * scale).toInt().coerceAtLeast(64)) }
        allpassL = Array(2) { i -> AllpassFilter((apBase[i] * scale).toInt().coerceAtLeast(32)) }
        allpassR = Array(2) { i -> AllpassFilter(((apBase[i] + 19) * scale).toInt().coerceAtLeast(32)) }

        vocalMidBiquad.setBandPass(sr, 2100.0, 0.85)
        deEssHighBiquadL.setBandPass(sr, 6500.0, 1.6)
        deEssHighBiquadR.setBandPass(sr, 6500.0, 1.6)
        subsonicHpf.setHighPass(sr, 30.0, 0.707)
        recomputeEqCoefficients()
        resetDspState()
    }

    private fun recomputeEqCoefficients() {
        eqBands[0].setLowShelf(sampleRate, 60.0, 0.707, smoothBandDb[0].toDouble())
        eqBands[1].setPeaking(sampleRate, 165.0, 1.00, smoothBandDb[1].toDouble())
        eqBands[2].setPeaking(sampleRate, 420.0, 1.10, smoothBandDb[2].toDouble())
        eqBands[3].setPeaking(sampleRate, 1850.0, 1.05, smoothBandDb[3].toDouble())
        eqBands[4].setPeaking(sampleRate, 4300.0, 1.20, smoothBandDb[4].toDouble())
        eqBands[5].setHighShelf(sampleRate, 10800.0, 0.707, smoothBandDb[5].toDouble())
    }

    private fun resetDspState() {
        eqBands.forEach { it.reset() }
        subsonicHpf.reset()
        vocalMidBiquad.reset()
        deEssHighBiquadL.reset()
        deEssHighBiquadR.reset()
        lowEnv = 0f; midEnv = 0f; highEnv = 0f
        lowLpL = 0f; lowLpR = 0f; midLpL = 0f; midLpR = 0f; highLpL = 0f; highLpR = 0f
        bassSplitL = 0f; bassSplitR = 0f
        bassHarmonicLp = 0f
        spatialApPrevIn = 0f; spatialApPrevOut = 0f
        crossLpL = 0f; crossLpR = 0f
        orbitPhaseRad = 0.0; orbitPanTarget = 0f; orbitPanSmooth = 0f; orbitFrontTarget = 1f; orbitFrontSmooth = 1f
        headShadowLpL = 0f; headShadowLpR = 0f
        rearPinnaLpL = 0f; rearPinnaLpR = 0f
        itdBufL.fill(0f); itdBufR.fill(0f); itdWriteIdx = 0
        haasBufL.fill(0f); haasBufR.fill(0f); haasWriteIdx = 0
        outRmsSq = 0f
        combsL.forEach { it.reset() }
        combsR.forEach { it.reset() }
        allpassL.forEach { it.reset() }
        allpassR.forEach { it.reset() }
        limiterGain = 1.0f
        samplesSinceControlUpdate = CONTROL_BLOCK_SAMPLES
    }

    private fun softClip(x: Float): Float {
        if (!x.isFinite()) return 0f
        if (abs(x) <= 0.88f) return x
        return (0.88f + 0.085f * tanh(((x - (if (x > 0) 0.88f else -0.88f)) / 0.085f).toDouble()).toFloat())
            .let { if (x < 0f) -abs(it) else abs(it) }
            .coerceIn(-0.975f, 0.975f)
    }

    private fun readFractionalRing(buf: FloatArray, writeIdx: Int, delaySamples: Float): Float {
        val clamped = delaySamples.coerceIn(0f, (ITD_RING_SIZE - 2).toFloat())
        val intPart = clamped.toInt()
        val frac = clamped - intPart
        val idx0 = (writeIdx - intPart) and ITD_RING_MASK
        val idx1 = (idx0 - 1) and ITD_RING_MASK
        val s0 = buf[idx0]
        val s1 = buf[idx1]
        return s0 + (s1 - s0) * frac
    }

    private fun floatToPcm16(sample: Float): Short =
        (sample.coerceIn(-1.0f, 1.0f) * 32767.0f).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()

    private fun dbToLinear(db: Float): Float = 10.0.pow(db / 20.0).toFloat()

    // ─── Filter primitives ──────────────────────────────────────────────────

    private class MonoBiquad {
        var b0 = 1.0; var b1 = 0.0; var b2 = 0.0; var a1 = 0.0; var a2 = 0.0
        private var z1 = 0.0; private var z2 = 0.0

        fun setBandPass(sampleRate: Int, freqHz: Double, q: Double) {
            val w0 = 2.0 * PI * freqHz.coerceIn(20.0, sampleRate * 0.45) / sampleRate
            val alpha = sin(w0) / (2.0 * q)
            val cosW0 = cos(w0)
            val a0 = 1.0 + alpha
            b0 = alpha / a0
            b1 = 0.0
            b2 = -alpha / a0
            a1 = (-2.0 * cosW0) / a0
            a2 = (1.0 - alpha) / a0
        }

        fun process(input: Float): Float {
            val x = input.toDouble()
            val y = b0 * x + z1
            z1 = b1 * x - a1 * y + z2
            z2 = b2 * x - a2 * y
            return y.toFloat()
        }

        fun reset() { z1 = 0.0; z2 = 0.0 }
    }

    private class StereoBiquad {
        private var b0 = 1.0; private var b1 = 0.0; private var b2 = 0.0; private var a1 = 0.0; private var a2 = 0.0
        private var z1L = 0.0; private var z2L = 0.0
        private var z1R = 0.0; private var z2R = 0.0

        fun setPeaking(sampleRate: Int, freqHz: Double, q: Double, gainDb: Double) {
            if (abs(gainDb) < 0.01) { setUnity(); return }
            val a = 10.0.pow(gainDb / 40.0)
            val w0 = 2.0 * PI * freqHz.coerceIn(20.0, sampleRate * 0.45) / sampleRate
            val alpha = sin(w0) / (2.0 * q)
            val cosW0 = cos(w0)
            val a0 = 1.0 + alpha / a
            b0 = (1.0 + alpha * a) / a0
            b1 = (-2.0 * cosW0) / a0
            b2 = (1.0 - alpha * a) / a0
            a1 = (-2.0 * cosW0) / a0
            a2 = (1.0 - alpha / a) / a0
        }

        fun setHighPass(sampleRate: Int, freqHz: Double, q: Double) {
            val w0 = 2.0 * PI * freqHz.coerceIn(10.0, sampleRate * 0.45) / sampleRate
            val cosW0 = cos(w0)
            val alpha = sin(w0) / (2.0 * q)
            val a0 = 1.0 + alpha
            b0 = ((1.0 + cosW0) / 2.0) / a0
            b1 = (-(1.0 + cosW0)) / a0
            b2 = ((1.0 + cosW0) / 2.0) / a0
            a1 = (-2.0 * cosW0) / a0
            a2 = (1.0 - alpha) / a0
        }

        fun setLowShelf(sampleRate: Int, freqHz: Double, q: Double, gainDb: Double) {
            if (abs(gainDb) < 0.01) { setUnity(); return }
            val a = 10.0.pow(gainDb / 40.0)
            val w0 = 2.0 * PI * freqHz.coerceIn(20.0, sampleRate * 0.45) / sampleRate
            val cosW0 = cos(w0)
            val sinW0 = sin(w0)
            val alpha = sinW0 / (2.0 * q)
            val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
            val a0 = (a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha
            b0 = (a * ((a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha)) / a0
            b1 = (2.0 * a * ((a - 1.0) - (a + 1.0) * cosW0)) / a0
            b2 = (a * ((a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha)) / a0
            a1 = (-2.0 * ((a - 1.0) + (a + 1.0) * cosW0)) / a0
            a2 = ((a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha) / a0
        }

        fun setHighShelf(sampleRate: Int, freqHz: Double, q: Double, gainDb: Double) {
            if (abs(gainDb) < 0.01) { setUnity(); return }
            val a = 10.0.pow(gainDb / 40.0)
            val w0 = 2.0 * PI * freqHz.coerceIn(20.0, sampleRate * 0.45) / sampleRate
            val cosW0 = cos(w0)
            val sinW0 = sin(w0)
            val alpha = sinW0 / (2.0 * q)
            val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
            val a0 = (a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha
            b0 = (a * ((a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha)) / a0
            b1 = (-2.0 * a * ((a - 1.0) + (a + 1.0) * cosW0)) / a0
            b2 = (a * ((a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha)) / a0
            a1 = (2.0 * ((a - 1.0) - (a + 1.0) * cosW0)) / a0
            a2 = ((a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha) / a0
        }

        private fun setUnity() { b0 = 1.0; b1 = 0.0; b2 = 0.0; a1 = 0.0; a2 = 0.0 }

        fun processL(input: Float): Float {
            val x = input.toDouble()
            val y = b0 * x + z1L
            z1L = b1 * x - a1 * y + z2L
            z2L = b2 * x - a2 * y
            return y.toFloat()
        }

        fun processR(input: Float): Float {
            val x = input.toDouble()
            val y = b0 * x + z1R
            z1R = b1 * x - a1 * y + z2R
            z2R = b2 * x - a2 * y
            return y.toFloat()
        }

        fun reset() { z1L = 0.0; z2L = 0.0; z1R = 0.0; z2R = 0.0 }
    }

    private class CombFilter(size: Int) {
        private val buffer = FloatArray(size)
        private var idx = 0
        private var filterStore = 0f

        fun process(input: Float, feedback: Float, damp: Float): Float {
            val out = buffer[idx]
            filterStore = out * (1f - damp) + filterStore * damp
            buffer[idx] = input + filterStore * feedback
            if (++idx >= buffer.size) idx = 0
            return out
        }

        fun reset() { buffer.fill(0f); idx = 0; filterStore = 0f }
    }

    private class AllpassFilter(size: Int) {
        private val buffer = FloatArray(size)
        private var idx = 0

        fun process(input: Float): Float {
            val bufOut = buffer[idx]
            val out = -input + bufOut
            buffer[idx] = input + bufOut * 0.5f
            if (++idx >= buffer.size) idx = 0
            return out
        }

        fun reset() { buffer.fill(0f); idx = 0 }
    }

    companion object {
        private const val CONTROL_BLOCK_SAMPLES = 64
        private const val ITD_RING_SIZE = 64
        private const val ITD_RING_MASK = ITD_RING_SIZE - 1
        private const val REVERB_DAMP = 0.36f
        private const val LIMITER_THRESHOLD = 0.86f
        private const val RMS_CEILING = 0.28f
        private const val ORBIT_LFO_HZ = 0.12
    }
}
