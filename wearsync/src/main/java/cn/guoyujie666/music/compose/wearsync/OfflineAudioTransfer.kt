package cn.guoyujie666.music.compose.wearsync

import androidx.annotation.RequiresApi
import java.io.File
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import kotlin.io.encoding.Base64
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.Serializable

@Serializable
internal data class AudioChunkRequest(val trackId: String, val index: Int)

/** Reuse the file lookup and SHA-256 across RPCs. A new transfer always starts at index zero. */
internal class AudioChunkProvider(private val find: suspend (String) -> File?) {
    @Volatile private var current: OfflineAudioSource? = null

    suspend fun chunk(request: AudioChunkRequest): AudioChunkPayload {
        val source = current?.takeIf { request.index > 0 && it.trackId == request.trackId }
            ?: OfflineAudioSource(request.trackId, find(request.trackId) ?: error("找不到音频")).also { current = it }
        return source.chunk(request.index)
    }
}

private const val CHUNK = WearSyncCodec.DEFAULT_CHUNK_BYTES

private fun chunkCount(size: Long): Int {
    require(size in 1..(Int.MAX_VALUE.toLong() * CHUNK)) { "无效的音频大小" }
    return ((size - 1) / CHUNK + 1).toInt()
}

private fun MessageDigest.hex() = digest().joinToString("") { "%02x".format(it) }

/** Keep the v1 JSON array and Content-Length without building a list of encoded chunks. */
internal class OfflineAudioSource(val trackId: String, private val file: File) {
    val size = file.length()
    private val modified = file.lastModified()
    private val count = chunkCount(size)
    private val sha by lazy {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(CHUNK)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        digest.hex()
    }

    private fun payload(index: Int, data: String) =
        AudioChunkPayload(trackId, file.name, index, count, size, sha, data)

    fun jsonLength(): Long {
        // CHUNK is divisible by three, so only the final Base64 block has padding.
        val metadata = WearSyncCodec.encode(payload(0, "")).toByteArray().size - 1
        val digits = (0 until count).sumOf { it.toString().length.toLong() }
        return 2L + (count - 1) + count.toLong() * metadata + digits + 4 * ((size + 2) / 3)
    }

    private fun read(input: RandomAccessFile, index: Int): AudioChunkPayload {
        require(index in 0 until count)
        check(file.length() == size && file.lastModified() == modified) { "音频已变更，请刷新列表" }
        val offset = index.toLong() * CHUNK
        if (input.filePointer != offset) input.seek(offset)
        val bytes = ByteArray(minOf(CHUNK.toLong(), size - offset).toInt())
        input.readFully(bytes)
        return payload(index, Base64.encode(bytes))
    }

    fun chunk(index: Int) = RandomAccessFile(file, "r").use { read(it, index) }

    suspend fun writeJson(output: OutputStream) {
        RandomAccessFile(file, "r").use { input ->
            output.write('['.code)
            repeat(count) { index ->
                currentCoroutineContext().ensureActive()
                if (index > 0) output.write(','.code)
                output.write(WearSyncCodec.encode(read(input, index)).toByteArray())
            }
            output.write(']'.code)
        }
    }
}

/** Receiving is watch-only (API 26+). Senders must still work on Android 7. */
@RequiresApi(26)
internal suspend fun receiveAudio(
    track: OfflineTrackDescriptor,
    directory: File,
    onProgress: (Float) -> Unit,
    next: suspend (Int) -> AudioChunkPayload,
): File {
    val name = track.fileName
    require(name.isNotBlank() && name != "." && name != ".." && '/' !in name && '\\' !in name)
    val count = chunkCount(track.sizeBytes)
    val destination = File(directory, name)
    check(directory.isDirectory || directory.mkdirs()) { "无法创建下载目录" }
    check(directory.usableSpace >= track.sizeBytes) { "手表存储空间不足" }
    val temp = File.createTempFile(".lx-audio-", ".part", directory)
    try {
        val digest = MessageDigest.getInstance("SHA-256")
        var expectedHash = track.sha256Hex
        temp.outputStream().use { output ->
            repeat(count) { index ->
                currentCoroutineContext().ensureActive()
                val chunk = next(index)
                if (index == 0 && expectedHash.isBlank()) expectedHash = chunk.sha256Hex
                check(chunk.transferId == track.id && chunk.fileName == name &&
                    chunk.chunkIndex == index && chunk.totalChunks == count &&
                    chunk.totalBytes == track.sizeBytes && expectedHash.equals(chunk.sha256Hex, true)
                ) { "音频分块不匹配，请刷新列表" }
                val bytes = Base64.decode(chunk.base64Data)
                check(bytes.size.toLong() == minOf(CHUNK.toLong(), track.sizeBytes - index.toLong() * CHUNK))
                output.write(bytes)
                digest.update(bytes)
                onProgress((index + 1f) / count)
            }
        }
        check(expectedHash.equals(digest.hex(), true)) { "音频校验失败" }
        currentCoroutineContext().ensureActive()
        Files.move(temp.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        return destination
    } finally {
        temp.delete()
    }
}
