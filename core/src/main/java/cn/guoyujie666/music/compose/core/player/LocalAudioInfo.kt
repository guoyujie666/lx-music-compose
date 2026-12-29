package cn.guoyujie666.music.compose.core.player

import android.content.ContentResolver
import android.content.res.AssetFileDescriptor
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

private const val LOCAL_PROBE_BYTES = 8 * 1024

/** Only read a bounded header, then seek over large embedded ID3 artwork if needed. */
internal fun inspectLocalAudioHeader(bytes: Long?, readAt: (offset: Long, count: Int) -> ByteArray): AudioStreamInfo? {
    val first = readAt(0L, LOCAL_PROBE_BYTES)
    if (first.size < 4) return null
    val offset = id3End(first)
    val info = if (offset > first.size - 64 && offset > 0 && (bytes == null || offset.toLong() < bytes)) {
        val next = readAt(offset.toLong(), LOCAL_PROBE_BYTES)
        audioStreamInfo(next, bytes, start = 0)
    } else {
        audioStreamInfo(first, bytes, start = offset)
    }
    // A container signature alone does not prove a FLAC/PCM stream's quality.
    return info.takeIf {
        it.codec !in setOf(null, "WAV", "MP4", "Ogg") &&
            (it.codec != "FLAC" || it.sampleRate != null && it.bits != null)
    }
}

private fun FileChannel.readAudioHeader(offset: Long, count: Int): ByteArray {
    val buffer = ByteBuffer.allocate(count)
    while (buffer.hasRemaining()) {
        val n = read(buffer, offset + buffer.position())
        if (n <= 0) break
    }
    return buffer.array().copyOf(buffer.position())
}

private fun MediaFormat.positiveInt(key: String, max: Int = Int.MAX_VALUE): Int? =
    runCatching { getInteger(key) }.getOrNull()?.takeIf { it in 1..max }

private fun codecForMime(mime: String?): String? = when (mime?.lowercase()) {
    "audio/flac", "audio/x-flac" -> "FLAC"
    "audio/alac" -> "ALAC"
    "audio/raw" -> "PCM"
    "audio/mpeg" -> "MP3"
    "audio/mpeg-l2" -> "MP2"
    "audio/mpeg-l1" -> "MP1"
    "audio/mp4a-latm", "audio/aac" -> "AAC"
    "audio/opus" -> "Opus"
    "audio/vorbis" -> "Vorbis"
    "audio/ac3" -> "AC3"
    "audio/eac3" -> "EAC3"
    else -> null
}

private fun extractLocalAudioInfo(descriptor: AssetFileDescriptor, bytes: Long?): AudioStreamInfo? {
    val extractor = MediaExtractor()
    try {
        // Supply only a local descriptor, never a URL or a whole-file decode.
        val length = descriptor.length
        if (length > 0L) {
            extractor.setDataSource(descriptor.fileDescriptor, descriptor.startOffset, length)
        } else if (descriptor.startOffset == 0L) {
            extractor.setDataSource(descriptor.fileDescriptor)
        } else return null
        for (index in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(index)
            val codec = codecForMime(format.getString(MediaFormat.KEY_MIME)) ?: continue
            return AudioStreamInfo(
                bytes = bytes,
                codec = codec,
                sampleRate = format.positiveInt(MediaFormat.KEY_SAMPLE_RATE, 768000),
                // Don't infer bit depth from the decoder's PCM output encoding.
                bits = format.positiveInt("bits-per-sample", 64),
                channels = format.positiveInt(MediaFormat.KEY_CHANNEL_COUNT, 32),
                kbps = format.positiveInt(MediaFormat.KEY_BIT_RATE)?.div(1000)?.takeIf { it > 0 },
            )
        }
    } finally {
        extractor.release()
    }
    return null
}

/**
 * Metadata-only inspection of a local, seekable audio file. Caller runs on a
 * bounded I/O dispatcher. Does not open an HTTP data source or decode samples.
 */
fun probeLocalAudioInfo(resolver: ContentResolver, uri: Uri): AudioStreamInfo? {
    if (uri.scheme == "file") {
        if (!uri.authority.isNullOrEmpty()) return null
        // App-owned downloads can use the ordinary file channel; still no decode.
        val localHeader = runCatching {
            RandomAccessFile(uri.path ?: return null, "r").use { file ->
                inspectLocalAudioHeader(file.length()) { offset, count -> file.channel.readAudioHeader(offset, count) }
            }
        }.getOrNull()
        if (localHeader?.codec in setOf("FLAC", "PCM", "Float PCM") &&
            localHeader?.sampleRate != null && localHeader.bits != null
        ) return localHeader
    } else if (uri.scheme != "content" || uri.authority != MediaStore.AUTHORITY) return null
    return runCatching {
        resolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
            val length = afd.length.takeIf { it > 0L }
            val header = runCatching {
                ParcelFileDescriptor.AutoCloseInputStream(ParcelFileDescriptor.dup(afd.fileDescriptor)).use { input ->
                    inspectLocalAudioHeader(length) { offset, count ->
                        val boundedCount = length?.let { minOf(count.toLong(), (it - offset).coerceAtLeast(0L)).toInt() } ?: count
                        input.channel.readAudioHeader(afd.startOffset + offset, boundedCount)
                    }
                }
            }.getOrNull()
            // FLAC STREAMINFO and WAV fmt are authoritative and do not need extractor I/O.
            if (header?.codec in setOf("FLAC", "PCM", "Float PCM") &&
                header?.sampleRate != null && header.bits != null
            ) return@use header
            val extracted = runCatching { extractLocalAudioInfo(afd, length) }.getOrNull()
            // Header identifies the actual codec; extractor fills parameters and prefers its bitrate.
            if (header != null && extracted != null &&
                (header.codec == extracted.codec || header.codec == "MP4A" && extracted.codec == "AAC")
            ) {
                header.copy(
                    codec = extracted.codec,
                    sampleRate = header.sampleRate ?: extracted.sampleRate,
                    bits = header.bits ?: extracted.bits,
                    channels = header.channels ?: extracted.channels,
                    kbps = extracted.kbps ?: header.kbps,
                    estimated = extracted.kbps == null && header.estimated,
                )
            } else extracted ?: header
        }
    }.getOrNull()
}
