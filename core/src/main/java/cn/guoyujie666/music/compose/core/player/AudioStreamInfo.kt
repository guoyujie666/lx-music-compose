@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package cn.guoyujie666.music.compose.core.player

import androidx.media3.extractor.FlacStreamMetadata
import androidx.media3.extractor.MpegAudioUtil
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.roundToInt

data class ProbedStream(val url: String, val info: AudioStreamInfo)

data class AudioStreamInfo(
    val bytes: Long? = null,
    val codec: String? = null,
    val sampleRate: Int? = null,
    val bits: Int? = null,
    val channels: Int? = null,
    val kbps: Int? = null,
    val estimated: Boolean = false,
) {
    fun description(): String? = buildList {
        codec?.let { add(it) }
        kbps?.let { add((if (estimated) "≈" else "") + "$it kbps") }
        bits?.let { add("$it bit") }
        sampleRate?.let {
            val khz = String.format(Locale.ROOT, "%.3f", it / 1000.0).trimEnd('0').trimEnd('.')
            add("$khz kHz")
        }
        channels?.let { add("$it ch") }
        bytes?.let { add(String.format(Locale.ROOT, "%.1f MB", it / 1_000_000.0)) }
    }.joinToString(" · ").ifEmpty { null }
}

private fun ByteArray.matches(offset: Int, text: String) =
    offset >= 0 && offset <= size - text.length && text.indices.all { this[offset + it].toInt() == text[it].code }

private fun ByteArray.u8(i: Int) = this[i].toInt() and 255

// A front cover embedded in ID3 can be much larger than our probe. Never allocate or
// sequentially skip the advertised tag size; request the audio frames separately.
internal fun id3End(data: ByteArray): Int {
    if (data.size < 10 || !data.matches(0, "ID3") || data.u8(3) !in 2..4) return 0
    var size = 0
    for (i in 6..9) {
        if (data.u8(i) > 127) return 0
        size = size * 128 + data.u8(i)
    }
    val footer = data.u8(3) == 4 && data.u8(5) and 16 != 0
    return size + if (footer) 20 else 10
}

internal fun audioStreamInfo(data: ByteArray, bytes: Long?, start: Int = id3End(data)): AudioStreamInfo {
    val base = AudioStreamInfo(bytes)
    if (start !in 0..data.size - 4) return base
    val buf = ByteBuffer.wrap(data)
    if (data.matches(start, "fLaC")) {
        val flac = base.copy(codec = "FLAC")
        if (data.size - start < 42 || buf.getInt(start + 4) and Int.MAX_VALUE != 34) return flac
        val meta = FlacStreamMetadata(data, start + 8)
        if (meta.sampleRate <= 0 || meta.bitsPerSample < 4) return flac
        val average = bytes?.takeIf { meta.totalSamples > 0 }?.let {
            (it * 0.008 * meta.sampleRate / meta.totalSamples).roundToInt().takeIf { rate -> rate in 1..100_000 }
        }
        return flac.copy(sampleRate = meta.sampleRate, bits = meta.bitsPerSample, channels = meta.channels,
            kbps = average, estimated = average != null)
    }
    if (data.matches(start, "RIFF") && data.matches(start + 8, "WAVE")) {
        buf.order(ByteOrder.LITTLE_ENDIAN)
        var pos = start + 12
        while (pos <= data.size - 24) {
            val size = buf.getInt(pos + 4)
            if (data.matches(pos, "fmt ") && size >= 16) {
                val format = buf.getShort(pos + 8).toInt()
                if (format != 1 && format != 3) break
                return base.copy(codec = if (format == 1) "PCM" else "Float PCM",
                    channels = buf.getShort(pos + 10).toInt().takeIf { it in 1..32 },
                    sampleRate = buf.getInt(pos + 12).takeIf { it in 1..768000 },
                    kbps = (buf.getInt(pos + 16) / 125).takeIf { it > 0 },
                    bits = buf.getShort(pos + 22).toInt().takeIf { it in 1..64 })
            }
            if (size !in 0..data.size - pos - 8) break
            pos += 8 + size + size % 2
        }
        return base.copy(codec = "WAV")
    }
    if (data.matches(start + 4, "ftyp")) {
        // Only read a complete audio sample entry, never infer depth from the MP4 container.
        for (i in start + 12..data.size - 32) {
            if (data.matches(i, "mp4a") || data.matches(i, "alac")) {
                if (buf.getInt(i - 4) < 36 || !data.matches(i - 16, "stsd")) continue
                val alac = data.matches(i, "alac")
                return base.copy(codec = if (alac) "ALAC" else "MP4A",
                    sampleRate = (buf.getInt(i + 28) ushr 16).takeIf { it > 0 },
                    channels = buf.getShort(i + 20).toInt().takeIf { it in 1..32 })
            }
        }
        return base.copy(codec = "MP4")
    }
    if (data.matches(start, "OggS") && data.size - start >= 27) {
        val pos = start + 27 + data.u8(start + 26)
        if (data.matches(pos, "OpusHead") && data.size - pos >= 19)
            return base.copy(codec = "Opus", channels = data.u8(pos + 9).takeIf { it > 0 }, sampleRate = 48000)
        if (data.matches(pos + 1, "vorbis") && data.size - pos >= 30) {
            buf.order(ByteOrder.LITTLE_ENDIAN)
            return base.copy(codec = "Vorbis", channels = data.u8(pos + 11).takeIf { it > 0 },
                sampleRate = buf.getInt(pos + 12).takeIf { it > 0 },
                kbps = (buf.getInt(pos + 20) / 1000).takeIf { it > 0 })
        }
        return base.copy(codec = "Ogg")
    }
    if (data.u8(start) == 255 && data.u8(start + 1) and 0xf6 == 0xf0 && data.size - start >= 7) {
        val rates = intArrayOf(96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000, 7350)
        val rate = rates.getOrNull((data.u8(start + 2) shr 2) and 15) ?: return base
        val config = ((data.u8(start + 2) and 1) shl 2) or (data.u8(start + 3) shr 6)
        return base.copy(codec = "AAC", sampleRate = rate, channels = if (config == 7) 8 else config.takeIf { it > 0 })
    }
    val header = MpegAudioUtil.Header()
    val word = buf.getInt(start)
    if (!header.setForHeaderData(word)) return base
    val layer = (word ushr 17) and 3
    val codec = "MP${4 - layer}"
    val audio = base.copy(codec = codec, sampleRate = header.sampleRate, channels = header.channels)
    // The first frame in a variable-rate MP3 is often a low-bitrate seek table.
    val xing = start + 4 + (if (header.version == 3) {
        if (header.channels == 1) 17 else 32
    } else if (header.channels == 1) 9 else 17)
    if (layer == 1 && data.matches(xing, "Xing")) {
        if (data.size - xing < 16 || buf.getInt(xing + 4) and 3 != 3) return audio
        val frames = buf.getInt(xing + 8)
        val length = buf.getInt(xing + 12)
        if (frames <= 0 || length <= 0) return audio
        val average = length * 0.008 * header.sampleRate / frames / header.samplesPerFrame
        return audio.copy(kbps = average.roundToInt().takeIf { it in 1..640 }, estimated = true)
    }
    return audio.copy(kbps = header.bitrate / 1000)
}
