package cn.guoyujie666.music.compose.wear.download

import android.graphics.BitmapFactory
import cn.guoyujie666.music.compose.core.lyric.LrcParser
import cn.guoyujie666.music.compose.core.lyric.TtmlLyricParser
import cn.guoyujie666.music.compose.core.lyric.TtmlLyricSerializer
import cn.guoyujie666.music.compose.core.model.LyricInfo
import cn.guoyujie666.music.compose.wear.lyrics.MAX_LYRIC_BYTES
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

private val wordTag = Regex("""<\d+,\d+>""")
private const val MAX_TAG = 16 * 1024 * 1024

internal fun downloadLyrics(info: LyricInfo, preferWords: Boolean): String? {
    val rawInput = info.lyric.trim()
    if (TtmlLyricParser.isTtml(rawInput)) {
        if (preferWords) {
            return rawInput.takeIf(::fitsLyricBudget)
        }
        val parsedTtml = TtmlLyricParser.parse(rawInput)
        return TtmlLyricSerializer.serializeStandardLrc(parsedTtml)?.takeIf(::fitsLyricBudget)
    }

    val parser = LrcParser()
    val parsed = parser.parseFileContent(info.lyric)
    val words = info.lxlyric?.takeIf { it.isNotBlank() } ?: parsed.lxlyric
        ?: parsed.lyric.takeIf(wordTag::containsMatchIn)
    val normal = (parsed.lyric.ifBlank { words.orEmpty() }).replace(wordTag, "").trim()
    if (normal.isBlank()) return null

    if (preferWords && !words.isNullOrBlank()) {
        val fullParsed = parser.parse(
            lrc = normal,
            tLrc = info.tlyric,
            rLrc = info.rlyric,
            lxLrc = words,
        )
        val ttml = TtmlLyricSerializer.serialize(fullParsed)
        if (ttml != null && fitsLyricBudget(ttml)) return ttml
    }

    if (!info.tlyric.isNullOrBlank()) {
        val fullParsed = parser.parse(lrc = normal, tLrc = info.tlyric)
        val standardWithTrans = TtmlLyricSerializer.serializeStandardLrc(fullParsed)
        if (standardWithTrans != null && fitsLyricBudget(standardWithTrans)) return standardWithTrans
    }
    return normal.takeIf(::fitsLyricBudget)
}

private fun fitsLyricBudget(text: String): Boolean =
    text.length * 2 + 16 < MAX_LYRIC_BYTES && text.toByteArray().size + 32 < MAX_LYRIC_BYTES

// Rewrite only the metadata. A cancelled or unsupported rewrite leaves the downloaded audio intact.
internal suspend fun embedWearTags(file: File, cover: ByteArray?, lyrics: String?) {
    if (cover == null && lyrics == null) return
    val temp = File(file.parentFile, file.name + ".tags.part")
    try {
        RandomAccessFile(file, "r").use { input ->
            RandomAccessFile(temp, "rw").use { output ->
                output.setLength(0)
                val magic = input.readInt()
                when {
                    magic == 0x664c6143 -> output.flac(input, cover, lyrics)
                    magic ushr 8 == 0x494433 || magic ushr 21 == 0x7ff ->
                        output.id3(input, magic, cover, lyrics)
                    else -> return
                }
                require(input.filePointer < input.length())
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    output.write(buffer, 0, count)
                }
            }
        }
        currentCoroutineContext().ensureActive()
        check(temp.renameTo(file))
    } finally {
        temp.delete()
    }
}

private fun syncSafe(n: Int): Int =
    (n and 127) or ((n and 0x3f80) shl 1) or ((n and 0x1fc000) shl 2) or ((n and 0xfe00000) shl 3)

private fun RandomAccessFile.readSize(safe: Boolean): Int {
    val n = readInt()
    if (!safe) return n
    require(n and 0x80808080.toInt() == 0)
    return (n and 127) or ((n ushr 1) and 0x3f80) or ((n ushr 2) and 0x1fc000) or ((n ushr 3) and 0xfe00000)
}

private fun RandomAccessFile.id3(input: RandomAccessFile, magic: Int, cover: ByteArray?, lyrics: String?) {
    val tagged = magic ushr 8 == 0x494433
    val version = if (tagged) magic and 255 else 4
    require(version in 3..4)
    val end = if (tagged) {
        require(input.readUnsignedShort() == 0) // no extended header, footer or unsynchronisation
        10L + input.readSize(true).also { require(it in 0..MAX_TAG) }
    } else {
        input.seek(0)
        0L
    }
    writeBytes("ID3")
    writeByte(version)
    writeShort(0)
    writeInt(0)
    fun frame(id: String, data: ByteArray) {
        writeBytes(id)
        writeInt(if (version == 4) syncSafe(data.size) else data.size)
        writeShort(0)
        write(data)
    }
    if (lyrics != null) {
        val data = if (version == 4) "\u0003und\u0000$lyrics".toByteArray()
        else "\u0001und\u0000\u0000".toByteArray() + lyrics.toByteArray(Charsets.UTF_16)
        frame("USLT", data)
    }
    if (cover != null) frame("APIC", "\u0000image/jpeg\u0000\u0003\u0000".toByteArray() + cover)
    val buffer = ByteArray(8192)
    while (input.filePointer + 10 <= end) {
        val id = ByteArray(4).also(input::readFully).toString(Charsets.US_ASCII)
        if (id.first() == '\u0000') break
        val size = input.readSize(version == 4)
        val flags = input.readUnsignedShort()
        require(size in 0..(end - input.filePointer))
        if ((id == "USLT" && lyrics != null) || (id == "APIC" && cover != null)) {
            input.seek(input.filePointer + size)
        } else {
            writeBytes(id)
            writeInt(if (version == 4) syncSafe(size) else size)
            writeShort(flags)
            input.copyBlock(this, size, buffer)
        }
    }
    input.seek(end)
    val length = filePointer
    require(length - 10 <= MAX_TAG)
    seek(6)
    writeInt(syncSafe(length.toInt() - 10))
    seek(length)
}

private fun RandomAccessFile.copyBlock(out: RandomAccessFile, size: Int, buffer: ByteArray) {
    var left = size
    while (left > 0) {
        val count = minOf(left, buffer.size)
        readFully(buffer, 0, count)
        out.write(buffer, 0, count)
        left -= count
    }
}

private fun RandomAccessFile.flac(input: RandomAccessFile, cover: ByteArray?, lyrics: String?) {
    writeBytes("fLaC")
    var lastOffset = 0L
    fun header(type: Int, size: Int) {
        require(size in 0..0xffffff)
        lastOffset = filePointer
        writeInt((type shl 24) or size)
    }
    val buffer = ByteArray(8192)
    var comments = false
    do {
        val block = input.readInt()
        val type = block ushr 24 and 127
        val size = block and 0xffffff
        require(input.filePointer + size <= MAX_TAG && type != 127)
        if (lastOffset == 0L) require(type == 0 && size == 34)
        when {
            type == 4 && lyrics != null -> {
                require(size <= MAX_LYRIC_BYTES)
                val data = vorbisLyrics(ByteArray(size).also(input::readFully), lyrics)
                header(4, data.size)
                write(data)
                comments = true
            }
            type == 6 && cover != null -> input.seek(input.filePointer + size)
            else -> {
                header(type, size)
                input.copyBlock(this, size, buffer)
            }
        }
    } while (block >= 0)
    if (!comments && lyrics != null) {
        val data = vorbisLyrics(ByteArray(8), lyrics)
        header(4, data.size)
        write(data)
    }
    if (cover != null) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(cover, 0, cover.size, bounds)
        header(6, 42 + cover.size)
        writeInt(3) // front cover
        writeInt(10)
        writeBytes("image/jpeg")
        writeInt(0)
        writeInt(bounds.outWidth.coerceAtLeast(0))
        writeInt(bounds.outHeight.coerceAtLeast(0))
        writeInt(24)
        writeInt(0)
        writeInt(cover.size)
        write(cover)
    }
    val end = filePointer
    require(end <= MAX_TAG)
    seek(lastOffset)
    val last = readUnsignedByte()
    seek(lastOffset)
    writeByte(last or 128)
    seek(end)
}

private fun vorbisLyrics(old: ByteArray, lyrics: String): ByteArray {
    val input = ByteBuffer.wrap(old).order(ByteOrder.LITTLE_ENDIAN)
    fun field(): ByteArray {
        val size = input.int
        require(size in 0..input.remaining())
        return ByteArray(size).also { input.get(it) }
    }
    val vendor = field()
    val entries = mutableListOf("LYRICS=$lyrics".toByteArray())
    val count = input.int
    require(count in 0..input.remaining() / 4)
    repeat(count) {
        val data = field()
        val key = data.toString(Charsets.UTF_8).substringBefore('=').uppercase()
        if (key !in listOf("LYRICS", "UNSYNCEDLYRICS", "SYNCEDLYRICS")) entries.add(data)
    }
    val bytes = ByteArrayOutputStream()
    DataOutputStream(bytes).use { out ->
        out.writeInt(Integer.reverseBytes(vendor.size))
        out.write(vendor)
        out.writeInt(Integer.reverseBytes(entries.size))
        entries.forEach {
            out.writeInt(Integer.reverseBytes(it.size))
            out.write(it)
        }
    }
    require(bytes.size() <= MAX_LYRIC_BYTES)
    return bytes.toByteArray()
}
