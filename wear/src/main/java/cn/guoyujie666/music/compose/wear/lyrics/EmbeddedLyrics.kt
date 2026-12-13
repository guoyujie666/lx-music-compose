package cn.guoyujie666.music.compose.wear.lyrics

import cn.guoyujie666.music.compose.core.lyric.LrcParser
import cn.guoyujie666.music.compose.core.lyric.LyricLine
import cn.guoyujie666.music.compose.core.lyric.ParsedLyric
import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

internal const val MAX_LYRIC_BYTES = 256 * 1024
private const val MAX_TAG_BYTES = 16 * 1024 * 1024

/** Read only tag blocks. Skip album pictures without retaining them or scanning the audio stream. */
internal fun readEmbeddedLyrics(input: InputStream): String? = try {
    val data = DataInputStream(input.buffered())
    val magic = data.readInt()
    when {
        magic ushr 8 == 0x494433 -> data.readId3(magic and 255)
        magic == 0x664c6143 -> data.readFlac()
        else -> null
    }
} catch (_: IOException) {
    null
}

private fun syncSafe(value: Int): Int {
    if ((value and 0x80808080.toInt()) != 0) return -1
    return ((value ushr 24) shl 21) or (((value ushr 16) and 127) shl 14) or
        (((value ushr 8) and 127) shl 7) or (value and 127)
}

private fun DataInputStream.readId3(version: Int): String? {
    if (version !in 2..4) return null
    readUnsignedByte() // revision
    val flags = readUnsignedByte()
    var remaining = syncSafe(readInt())
    if (remaining !in 1..MAX_TAG_BYTES) return null
    if (flags and 0x40 != 0) {
        if (version == 2 || remaining < 4) return null
        val size = readInt()
        val extra = if (version == 4) syncSafe(size) - 4 else size
        if (extra !in 0..remaining - 4 || skipBytes(extra) != extra) return null
        remaining -= extra + 4
    }
    val header = if (version == 2) 6 else 10
    while (remaining >= header) {
        val id = ByteArray(if (version == 2) 3 else 4).also { readFully(it) }.toString(Charsets.US_ASCII)
        if (id.first() == '\u0000') return null
        val length = when (version) {
            2 -> (readUnsignedByte() shl 16) or readUnsignedShort()
            3 -> readInt()
            else -> syncSafe(readInt())
        }
        val frameFlags = if (version == 2) 0 else readUnsignedShort()
        remaining -= header
        if (length !in 1..remaining) return null
        remaining -= length
        if ((id == "USLT" || id == "ULT") && length in 5..MAX_LYRIC_BYTES && frameFlags and 255 == 0) {
            val frame = ByteArray(length).also { readFully(it) }
            val charset = when (frame[0].toInt()) {
                0 -> Charsets.ISO_8859_1
                1 -> Charsets.UTF_16
                2 -> Charsets.UTF_16BE
                3 -> Charsets.UTF_8
                else -> continue
            }
            val step = if (frame[0].toInt() in 1..2) 2 else 1
            // Skip encoding, three-byte language, and the terminated content descriptor.
            var pos = 4
            while (pos + step <= length) {
                val terminator = frame[pos].toInt() == 0 && (step == 1 || frame[pos + 1].toInt() == 0)
                pos += step
                if (terminator) {
                    val bodyCharset = if (frame[0].toInt() == 1 && frame[4] == 0xff.toByte() &&
                        frame[5] == 0xfe.toByte() && pos + 1 < length && frame[pos] != 0xfe.toByte()
                    ) Charsets.UTF_16LE else charset
                    val text = String(frame, pos, length - pos, bodyCharset).trim('\u0000', '\uFEFF').trim()
                    if (text.isNotBlank()) return text
                    break
                }
            }
        } else if (skipBytes(length) != length) return null
    }
    return null
}

private fun DataInputStream.readFlac(): String? {
    var remaining = MAX_TAG_BYTES
    while (remaining >= 4) {
        val block = readInt()
        val length = block and 0xffffff
        remaining -= length + 4
        if (remaining < 0) return null
        if ((block ushr 24) and 127 == 4 && length in 8..MAX_LYRIC_BYTES) {
            val comments = ByteBuffer.wrap(ByteArray(length).also { readFully(it) }).order(ByteOrder.LITTLE_ENDIAN)
            val vendorLength = comments.int
            if (vendorLength !in 0..comments.remaining() - 4) return null
            comments.position(comments.position() + vendorLength)
            val count = comments.int
            if (count !in 0..comments.remaining() / 4) return null
            repeat(count) {
                if (comments.remaining() < 4) return null
                val size = comments.int
                if (size !in 0..comments.remaining()) return null
                val text = String(comments.array(), comments.position(), size, Charsets.UTF_8)
                comments.position(comments.position() + size)
                if (text.substringBefore('=').uppercase() in listOf("LYRICS", "UNSYNCEDLYRICS", "SYNCEDLYRICS")) {
                    text.substringAfter('=', "").trim().takeIf { it.isNotEmpty() }?.let { return it }
                }
            }
        } else if (skipBytes(length) != length) return null
        if (block < 0) break
    }
    return null
}

internal fun parseLocalLyrics(parser: LrcParser, raw: String): ParsedLyric? {
    val info = parser.parseFileContent(raw.removePrefix("\uFEFF"))
    val timed = parser.parse(info.lyric, info.tlyric, info.rlyric, info.lxlyric)
    if (timed.lines.isNotEmpty()) return timed
    // Untimed lines stay in file order. The screen must not offer seeking for this sentinel.
    val plain = info.lyric.lineSequence().map(String::trim).filter { it.isNotBlank() && !it.startsWith('[') }
        .take(2_000).map { text -> LyricLine(Long.MAX_VALUE, text) }.toList()
    return if (plain.isEmpty()) null else ParsedLyric(plain)
}
