package cn.guoyujie666.music.compose.wear

import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import cn.guoyujie666.music.compose.core.model.KnownSources
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.isScopedSodaTrackId
import cn.guoyujie666.music.compose.core.model.canonicalizeSodaAlias
import cn.guoyujie666.music.compose.core.model.isSodaSource
import cn.guoyujie666.music.compose.core.model.hasUsableSodaIdentity
import cn.guoyujie666.music.compose.core.model.MusicInfoMetaOnline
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
    val onlineSong: MusicInfo? = null,
    val streamQuality: String? = null,
)

@Serializable
internal data class PersistedWearPlaybackState(
    val queue: List<PersistedWearTrack> = emptyList(),
    val currentIndex: Int = 0,
    val positionMs: Long = 0L,
    val playMode: String = WearPlayMode.ListLoop.name,
    val playbackSpeed: Float = 1f,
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

private const val EXTRA_ONLINE_SONG = "lx.onlineSong"
private const val EXTRA_STREAM_QUALITY = "lx.streamQuality"
private val songJson = Json { ignoreUnknownKeys = true }

internal fun MediaItem.withStreamQuality(quality: String?): MediaItem {
    if (quality == null) return this
    val extras = Bundle(mediaMetadata.extras ?: Bundle.EMPTY)
    extras.putString(EXTRA_STREAM_QUALITY, quality)
    return buildUpon().setMediaMetadata(mediaMetadata.buildUpon().setExtras(extras).build()).build()
}

internal val MediaItem.streamQuality: String?
    get() = mediaMetadata.extras?.getString(EXTRA_STREAM_QUALITY)

// Media3 sends metadata extras to reconnecting controllers, unlike a process-local tag.
internal fun MediaItem.withOnlineSong(song: MusicInfo?): MediaItem {
    if (song == null || song.isLocal || song.id != mediaId) return this
    val extras = mediaMetadata.extras?.let { Bundle(it) } ?: Bundle()
    extras.putString(EXTRA_ONLINE_SONG, songJson.encodeToString(MusicInfo.serializer(), song))
    return buildUpon().setMediaMetadata(mediaMetadata.buildUpon().setExtras(extras).build()).build()
}

internal fun MediaItem.onlineSong(): MusicInfo? {
    val encoded = mediaMetadata.extras?.getString(EXTRA_ONLINE_SONG) ?: return null
    return runCatching { songJson.decodeFromString(MusicInfo.serializer(), encoded) }.getOrNull()
        ?.takeIf { it.id == mediaId && !it.isLocal && (!isSodaSource(it.source) || it.hasUsableSodaIdentity()) }
        ?.canonicalizeSodaAlias()
}

private fun PersistedWearTrack.legacyOnlineSong(): MusicInfo? {
    if (Uri.parse(uri).scheme !in listOf("http", "https") || isScopedSodaTrackId(mediaId)) return null
    val source = mediaId.substringBefore('_')
    val songId = mediaId.substringAfter('_', "")
    if (source !in KnownSources.allOnline || songId.isBlank()) return null
    return MusicInfo(mediaId, title, artist, source, meta = MusicInfoMetaOnline(songId, album, artworkUri))
}

internal fun PersistedWearTrack.toMediaItem(): MediaItem {
    // If explicit metadata is damaged, don't strip its origin and infer a raw
    // Soda ID from the cache key. Legacy reconstruction is for absent metadata only.
    val online = if (onlineSong != null) onlineSong.takeIf { it.id == mediaId && (!isSodaSource(it.source) || it.hasUsableSodaIdentity()) }
        ?.canonicalizeSodaAlias() else legacyOnlineSong()
    return MediaItem.Builder()
        .setMediaId(online?.id ?: mediaId)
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
        .withOnlineSong(online)
        .withStreamQuality(streamQuality)
}

internal fun MediaItem.toPersistedWearTrack(): PersistedWearTrack? {
    val uriStr = localConfiguration?.uri?.toString() ?: mediaId.takeIf { it.isNotBlank() } ?: return null
    val song = onlineSong()
    return PersistedWearTrack(
        mediaId = song?.id ?: mediaId.ifBlank { uriStr },
        uri = uriStr,
        title = mediaMetadata.title?.toString().orEmpty(),
        artist = mediaMetadata.artist?.toString().orEmpty(),
        album = mediaMetadata.albumTitle?.toString().orEmpty(),
        artworkUri = mediaMetadata.artworkUri?.toString(),
        onlineSong = song,
        streamQuality = streamQuality,
    )
}

internal fun parseWearPlayMode(name: String?): WearPlayMode =
    WearPlayMode.entries.firstOrNull { it.name == name } ?: WearPlayMode.ListLoop
