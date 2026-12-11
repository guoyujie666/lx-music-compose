package cn.guoyujie666.music.compose.wear

import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal enum class WearPlayMode {
    ListLoop,
    SingleLoop,
    ListOrder,
    Random,
    StopAfterTrack;

    fun next(): WearPlayMode = when (this) {
        ListLoop -> SingleLoop
        SingleLoop -> ListOrder
        ListOrder -> Random
        Random -> StopAfterTrack
        StopAfterTrack -> ListLoop
    }
}

@Serializable
internal data class PersistedWearTrack(
    val mediaId: String,
    val uri: String,
    val title: String,
    val artist: String = "",
    val album: String = "",
    val artworkUri: String? = null,
)

@Serializable
internal data class PersistedWearPlaybackState(
    val queue: List<PersistedWearTrack> = emptyList(),
    val currentIndex: Int = 0,
    val positionMs: Long = 0L,
    val playMode: String = WearPlayMode.ListLoop.name,
    val playbackSpeed: Float = 1f,
    val audioOffloadEnabled: Boolean = true,
)

internal class WearPlaybackStateStore(context: Context) {
    private val prefs = context.getSharedPreferences("wear_playback_state", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun load(): PersistedWearPlaybackState {
        val raw = prefs.getString(KEY_STATE, null) ?: return PersistedWearPlaybackState()
        return runCatching {
            json.decodeFromString(PersistedWearPlaybackState.serializer(), raw)
        }.getOrDefault(PersistedWearPlaybackState())
    }

    fun save(state: PersistedWearPlaybackState) {
        val encoded = runCatching {
            json.encodeToString(PersistedWearPlaybackState.serializer(), state)
        }.getOrNull() ?: return
        prefs.edit().putString(KEY_STATE, encoded).apply()
    }

    companion object {
        private const val KEY_STATE = "state_v1"
    }
}

internal fun PersistedWearTrack.toMediaItem(): MediaItem = MediaItem.Builder()
    .setMediaId(mediaId)
    .setUri(Uri.parse(uri))
    .setMediaMetadata(
        MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setAlbumTitle(album)
            .apply { artworkUri?.takeIf(String::isNotBlank)?.let { setArtworkUri(Uri.parse(it)) } }
            .build(),
    )
    .build()

internal fun MediaItem.toPersistedWearTrack(): PersistedWearTrack? {
    val uriStr = localConfiguration?.uri?.toString() ?: mediaId.takeIf { it.isNotBlank() } ?: return null
    return PersistedWearTrack(
        mediaId = mediaId.ifBlank { uriStr },
        uri = uriStr,
        title = mediaMetadata.title?.toString().orEmpty(),
        artist = mediaMetadata.artist?.toString().orEmpty(),
        album = mediaMetadata.albumTitle?.toString().orEmpty(),
        artworkUri = mediaMetadata.artworkUri?.toString(),
    )
}

internal fun parseWearPlayMode(name: String?): WearPlayMode =
    WearPlayMode.entries.firstOrNull { it.name == name } ?: WearPlayMode.ListLoop
