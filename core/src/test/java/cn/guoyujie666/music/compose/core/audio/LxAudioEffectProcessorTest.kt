package cn.guoyujie666.music.compose.core.audio

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

class LxAudioEffectProcessorTest {

    private fun configuredProcessor(
        encoding: Int = C.ENCODING_PCM_FLOAT,
        sampleRate: Int = 48_000,
    ): LxAudioEffectProcessor {
        val processor = LxAudioEffectProcessor()
        processor.configure(AudioProcessor.AudioFormat(sampleRate, 2, encoding))
        processor.flush()
        return processor
    }

    private fun runFloatSine(
        processor: LxAudioEffectProcessor,
        freqHz: Double,
        amplitude: Float = 0.25f,
        leftAmpScale: Float = 1.0f,
        rightAmpScale: Float = 1.0f,
        frames: Int = 9600,
        sampleRate: Int = 48_000,
    ): Pair<FloatArray, FloatArray> {
        val inBuf = ByteBuffer.allocateDirect(frames * 8).order(ByteOrder.nativeOrder())
        for (n in 0 until frames) {
            val s = (sin(2.0 * PI * freqHz * n / sampleRate) * amplitude).toFloat()
            inBuf.putFloat(s * leftAmpScale)
            inBuf.putFloat(s * rightAmpScale)
        }
        inBuf.flip()
        processor.queueInput(inBuf)
        val outBuf = processor.getOutput().order(ByteOrder.nativeOrder())
        val outL = FloatArray(frames)
        val outR = FloatArray(frames)
        for (n in 0 until frames) {
            outL[n] = outBuf.float
            outR[n] = outBuf.float
        }
        return outL to outR
    }

    private fun rms(samples: FloatArray, start: Int = samples.size / 2): Double {
        var sum = 0.0
        val count = samples.size - start
        for (i in start until samples.size) {
            sum += samples[i] * samples[i]
        }
        return sqrt(sum / count.coerceAtLeast(1))
    }

    @Test
    fun offPresetIsBitExactPassthrough() {
        val processor = configuredProcessor()
        processor.updateSettings(SoundEffectSettings(enabled = false, preset = SoundEffectPreset.Off))

        val input = ByteBuffer.allocateDirect(64 * 8).order(ByteOrder.nativeOrder())
        val expected = FloatArray(128) { i -> (i - 64) / 100f }
        expected.forEach { input.putFloat(it) }
        input.flip()

        processor.queueInput(input)
        val output = processor.getOutput().order(ByteOrder.nativeOrder())
        for (v in expected) {
            assertEquals(v, output.float, 0.0f)
        }
    }

    @Test
    fun surround3DExpandsStereoSideFieldAudibly() {
        val dryProc = configuredProcessor()
        dryProc.updateSettings(SoundEffectSettings(enabled = false, preset = SoundEffectPreset.Off))
        val (dryL, dryR) = runFloatSine(dryProc, freqHz = 1200.0, amplitude = 0.25f, leftAmpScale = 1.0f, rightAmpScale = 0.4f)
        val drySide = FloatArray(dryL.size) { i -> 0.5f * (dryL[i] - dryR[i]) }

        val surProc = configuredProcessor()
        surProc.updateSettings(SoundEffectSettings(enabled = true, preset = SoundEffectPreset.Surround3D, strength = 1.0f))
        val (surL, surR) = runFloatSine(surProc, freqHz = 1200.0, amplitude = 0.25f, leftAmpScale = 1.0f, rightAmpScale = 0.4f)
        val surSide = FloatArray(surL.size) { i -> 0.5f * (surL[i] - surR[i]) }

        assertTrue("Expected 3D surround to widen stereo side energy", rms(surSide) > rms(drySide) * 1.25)
    }

    @Test
    fun clearVocalBoostsMidVoicePresenceOverLowMud() {
        val proc = configuredProcessor()
        proc.updateSettings(SoundEffectSettings(enabled = true, preset = SoundEffectPreset.ClearVocal, strength = 1.0f))

        val (vocalL, _) = runFloatSine(proc, freqHz = 1850.0, amplitude = 0.20f)
        proc.flush()
        val (mudL, _) = runFloatSine(proc, freqHz = 420.0, amplitude = 0.20f)

        assertTrue("Expected ClearVocal to boost 1.85kHz relative to 420Hz mud", rms(vocalL) > rms(mudL) * 1.45)
    }

    @Test
    fun allPresetsPreventClippingAndProduceFiniteOutputUnderExtremeDrive() {
        for (preset in SoundEffectPreset.entries) {
            val proc = configuredProcessor(encoding = C.ENCODING_PCM_FLOAT)
            proc.updateSettings(SoundEffectSettings(enabled = preset != SoundEffectPreset.Off, preset = preset, strength = 1.0f))
            val (outL, outR) = runFloatSine(proc, freqHz = 80.0, amplitude = 0.98f, frames = 4800)
            for (i in outL.indices) {
                assertTrue("Preset $preset produced non-finite L sample", outL[i].isFinite())
                assertTrue("Preset $preset produced non-finite R sample", outR[i].isFinite())
                assertTrue("Preset $preset clipped L: ${outL[i]}", abs(outL[i]) <= 1.0f)
                assertTrue("Preset $preset clipped R: ${outR[i]}", abs(outR[i]) <= 1.0f)
            }
        }
    }

    @Test
    fun pcm16PathProducesValidEnhancedSamples() {
        val proc = configuredProcessor(encoding = C.ENCODING_PCM_16BIT)
        proc.updateSettings(SoundEffectSettings(enabled = true, preset = SoundEffectPreset.DeepBass, strength = 0.9f))
        val frames = 4800
        val inBuf = ByteBuffer.allocateDirect(frames * 4).order(ByteOrder.nativeOrder())
        for (n in 0 until frames) {
            val s = (sin(2.0 * PI * 70.0 * n / 48_000.0) * 8000.0).toInt().toShort()
            inBuf.putShort(s)
            inBuf.putShort(s)
        }
        inBuf.flip()
        proc.queueInput(inBuf)
        val outBuf = proc.getOutput().order(ByteOrder.nativeOrder())
        assertEquals(frames * 4, outBuf.remaining())
        var maxAbs = 0
        repeat(frames * 2) {
            val v = abs(outBuf.short.toInt())
            if (v > maxAbs) maxAbs = v
        }
        assertTrue("Expected boosted low-frequency amplitude in PCM16 mode", maxAbs > 9500)
    }

    @Test
    fun surround3DOrbitCreatesSmoothEarWrappingStereoMovement() {
        val proc = configuredProcessor(sampleRate = 48_000)
        proc.updateSettings(SoundEffectSettings(enabled = true, preset = SoundEffectPreset.Surround3D, strength = 1.0f))
        // ~2.1s covers a quarter-orbit at 0.12Hz so L/R balance shifts smoothly without clipping
        val (outL, outR) = runFloatSine(proc, freqHz = 1000.0, amplitude = 0.25f, frames = 100_000, sampleRate = 48_000)
        val lateL = rms(outL, start = 80_000)
        val lateR = rms(outR, start = 80_000)
        val ratio = maxOf(lateL, lateR) / minOf(lateL, lateR).coerceAtLeast(1e-6)
        assertTrue("Expected audible binaural 3D orbit L/R shift (ratio=$ratio)", ratio > 1.20)
        assertTrue("Expected orbit not to collapse one ear (ratio=$ratio)", ratio < 3.5)
    }

    @Test
    fun surround360KeepsSubBassMonoAnchoredWhileWrappingHighs() {
        val proc = configuredProcessor(sampleRate = 48_000)
        proc.updateSettings(SoundEffectSettings(enabled = true, preset = SoundEffectPreset.Surround3D, strength = 1.0f))
        // Drive a pure 70Hz sub-bass tone across a quarter orbit: L/R should stay tightly centered
        val (bassL, bassR) = runFloatSine(proc, freqHz = 70.0, amplitude = 0.25f, frames = 100_000, sampleRate = 48_000)
        val subSide = FloatArray(20_000) { i -> 0.5f * (bassL[80_000 + i] - bassR[80_000 + i]) }
        val subMid = FloatArray(20_000) { i -> 0.5f * (bassL[80_000 + i] + bassR[80_000 + i]) }
        assertTrue("Expected sub-bass to remain tightly mono-anchored", rms(subSide, 0) < rms(subMid, 0) * 0.12)
    }

    @Test
    fun smartAdaptivePreservesHeadroomOnHotMasters() {
        val proc = configuredProcessor(sampleRate = 48_000)
        proc.updateSettings(SoundEffectSettings(enabled = true, preset = SoundEffectPreset.DeepBass, strength = 1.0f, smartAdaptive = true))
        val (outL, outR) = runFloatSine(proc, freqHz = 65.0, amplitude = 0.85f, frames = 9600, sampleRate = 48_000)
        for (i in outL.indices) {
            assertTrue("Smart adaptive output must stay finite", outL[i].isFinite() && outR[i].isFinite())
            assertTrue("Smart adaptive must prevent clipping", abs(outL[i]) <= 0.98f && abs(outR[i]) <= 0.98f)
        }
    }
}
