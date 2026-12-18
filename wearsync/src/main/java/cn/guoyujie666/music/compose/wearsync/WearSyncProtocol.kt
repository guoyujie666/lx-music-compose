package cn.guoyujie666.music.compose.wearsync

import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.UserApiInfo
import java.security.MessageDigest
import java.util.Base64
import kotlin.random.Random
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
enum class PlaybackTarget {
    Watch,
    Phone,
}

@Serializable
enum class WearTransportKind {
    Auto,
    DataLayer,
    Lan,
    BluetoothRfcomm,
}

@Serializable
enum class SyncMergeStrategy {
    Merge,
    Overwrite,
}

@Serializable
data class RemoteTrackSnapshot(
    val mediaId: String = "",
    val title: String = "",
    val artist: String = "",
    val artworkUri: String? = null,
    val source: String = "",
    val lyricId: String = "",
)

@Serializable
data class RemotePlaybackState(
    val currentTrack: RemoteTrackSnapshot? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playMode: String = "listLoop",
    val volumePercent: Int = 70,
    val isLoved: Boolean = false,
    val queuePreview: List<RemoteTrackSnapshot> = emptyList(),
    val updatedAtMs: Long = 0L,
    val playbackSpeed: Float = 1f,
)

@Serializable
data class RemoteControlCommand(
    val action: String,
    val longArg: Long = 0L,
    val intArg: Int = 0,
    val stringArg: String = "",
) {
    companion object {
        const val ACTION_TOGGLE_PLAY = "toggle_play"
        const val ACTION_PREVIOUS = "previous"
        const val ACTION_NEXT = "next"
        const val ACTION_SEEK_TO = "seek_to"
        const val ACTION_SET_VOLUME = "set_volume"
        const val ACTION_CYCLE_PLAY_MODE = "cycle_play_mode"
        const val ACTION_TOGGLE_LOVE = "toggle_love"
        const val ACTION_PLAY_PLAYLIST = "play_playlist"
    }
}

@Serializable
data class SyncPlaylistMeta(
    val id: String,
    val name: String,
    val source: String? = null,
    val sourceListId: String? = null,
)

@Serializable
data class UserApiSyncScript(
    val info: UserApiInfo,
    val scriptContent: String,
)

/**
 * Cross-device sync payload for playlists, favorites, settings, and user-imported custom JS scripts.
 * Never carries built-in playable audio sources.
 */
@Serializable
data class SyncBundlePayload(
    val strategy: SyncMergeStrategy = SyncMergeStrategy.Merge,
    val defaultList: List<MusicInfo> = emptyList(),
    val loveList: List<MusicInfo> = emptyList(),
    val userLists: List<SyncPlaylistMeta> = emptyList(),
    val userListSongs: Map<String, List<MusicInfo>> = emptyMap(),
    val customScripts: List<UserApiSyncScript> = emptyList(),
    val playQuality: String? = null,
    val sourceNameType: String? = null,
    val generatedAtMs: Long = 0L,
)

@Serializable
data class ProxyUrlRequest(
    val song: MusicInfo,
    val quality: String = "128k",
)

@Serializable
data class ProxyUrlResponse(
    val ok: Boolean,
    val url: String? = null,
    val resolvedSong: MusicInfo? = null,
    val reason: String? = null,
)

@Serializable
data class OfflineTrackDescriptor(
    val id: String,
    val fileName: String,
    val title: String,
    val artist: String,
    val sizeBytes: Long,
    val sha256Hex: String = "",
)

@Serializable
data class OfflineCatalogResponse(
    val items: List<OfflineTrackDescriptor> = emptyList(),
)

@Serializable
data class AudioChunkPayload(
    val transferId: String,
    val fileName: String,
    val chunkIndex: Int,
    val totalChunks: Int,
    val totalBytes: Long,
    val sha256Hex: String,
    val base64Data: String,
)

@Serializable
data class PingResponse(
    val ok: Boolean,
    val deviceName: String = "",
    val protocolVersion: Int = PROTOCOL_VERSION,
) {
    companion object {
        const val PROTOCOL_VERSION = 1
    }
}

@Serializable
data class DiscoveredLanPeer(
    val name: String,
    val host: String,
    val port: Int,
)

object WearSyncCodec {
    val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
        coerceInputValues = true
    }

    inline fun <reified T> encode(value: T): String = json.encodeToString(value)

    inline fun <reified T> decode(raw: String): T = json.decodeFromString(raw)

    fun generatePairingCode(): String = Random.nextInt(100_000, 1_000_000).toString()

    fun isValidPairingCode(code: String): Boolean = code.length == 6 && code.all { it.isDigit() }

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun splitAudioIntoChunks(
        transferId: String,
        fileName: String,
        bytes: ByteArray,
        chunkSize: Int = DEFAULT_CHUNK_BYTES,
    ): List<AudioChunkPayload> {
        require(chunkSize > 0) { "chunkSize must be positive" }
        val sha = sha256Hex(bytes)
        if (bytes.isEmpty()) {
            return listOf(
                AudioChunkPayload(
                    transferId = transferId,
                    fileName = fileName,
                    chunkIndex = 0,
                    totalChunks = 1,
                    totalBytes = 0L,
                    sha256Hex = sha,
                    base64Data = "",
                ),
            )
        }
        val totalChunks = (bytes.size + chunkSize - 1) / chunkSize
        val encoder = Base64.getEncoder()
        return (0 until totalChunks).map { index ->
            val start = index * chunkSize
            val end = minOf(start + chunkSize, bytes.size)
            val slice = bytes.copyOfRange(start, end)
            AudioChunkPayload(
                transferId = transferId,
                fileName = fileName,
                chunkIndex = index,
                totalChunks = totalChunks,
                totalBytes = bytes.size.toLong(),
                sha256Hex = sha,
                base64Data = encoder.encodeToString(slice),
            )
        }
    }

    const val DEFAULT_CHUNK_BYTES = 48 * 1024
    const val DEFAULT_LAN_PORT = 18426
    const val NSD_SERVICE_TYPE = "_lxmusicwear._tcp."
}

/**
 * Reassembles chunked offline audio payloads and verifies SHA-256 integrity on completion.
 */
class AudioChunkAssembler(
    val transferId: String,
    val fileName: String,
    val totalChunks: Int,
    val expectedSha256: String,
) {
    private val chunks = arrayOfNulls<ByteArray>(totalChunks.coerceAtLeast(1))
    private var receivedCount = 0

    val progress: Float
        get() = if (chunks.isEmpty()) 1f else receivedCount.toFloat() / chunks.size.toFloat()

    val isComplete: Boolean
        get() = receivedCount >= chunks.size

    fun accept(payload: AudioChunkPayload): Boolean {
        if (payload.transferId != transferId) return false
        if (payload.chunkIndex !in chunks.indices) return false
        if (chunks[payload.chunkIndex] == null) {
            chunks[payload.chunkIndex] = if (payload.base64Data.isEmpty()) {
                ByteArray(0)
            } else {
                Base64.getDecoder().decode(payload.base64Data)
            }
            receivedCount++
        }
        return true
    }

    fun assembleAndVerify(): Result<ByteArray> {
        if (!isComplete) {
            return Result.failure(IllegalStateException("Incomplete chunks: $receivedCount/${chunks.size}"))
        }
        val totalSize = chunks.sumOf { it?.size ?: 0 }
        val result = ByteArray(totalSize)
        var offset = 0
        for (chunk in chunks) {
            val data = chunk ?: ByteArray(0)
            System.arraycopy(data, 0, result, offset, data.size)
            offset += data.size
        }
        val actualSha = WearSyncCodec.sha256Hex(result)
        if (expectedSha256.isNotBlank() && !actualSha.equals(expectedSha256, ignoreCase = true)) {
            return Result.failure(IllegalStateException("SHA-256 mismatch: expected=$expectedSha256 actual=$actualSha"))
        }
        return Result.success(result)
    }
}
