package cn.guoyujie666.music.compose.wearsync

import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.UserApiInfo
import java.security.MessageDigest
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
    val sodaOrigin: Map<String, String> = emptyMap(),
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
    val exactQuality: Boolean = false,
)

@Serializable
data class ProxyUrlResponse(
    val ok: Boolean,
    val url: String? = null,
    val resolvedSong: MusicInfo? = null,
    val reason: String? = null,
    val resolvedQuality: String? = null,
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
    // Optional capability preserves protocol v1 compatibility; absent on older phones.
    val sodaAliasRouting: Boolean = false,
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

    const val DEFAULT_CHUNK_BYTES = 48 * 1024
    const val DEFAULT_LAN_PORT = 18426
    const val NSD_SERVICE_TYPE = "_lxmusicwear._tcp."
}
