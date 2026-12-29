package cn.guoyujie666.music.compose.wear

import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import cn.guoyujie666.music.compose.core.model.KnownSources
import cn.guoyujie666.music.compose.core.model.MusicInfo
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
        ?.takeIf { it.id == mediaId && !it.isLocal }
}

private fun PersistedWearTrack.legacyOnlineSong(): MusicInfo? {
    if (Uri.parse(uri).scheme !in listOf("http", "https")) return null
    val source = mediaId.substringBefore('_')
    val songId = mediaId.substringAfter('_', "")
    if (source !in KnownSources.allOnline || songId.isBlank()) return null
    return MusicInfo(mediaId, title, artist, source, meta = MusicInfoMetaOnline(songId, album, artworkUri))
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
    .withOnlineSong(onlineSong ?: legacyOnlineSong())
    .withStreamQuality(streamQuality)

internal fun PersistedWearTrack.isOnlineTrack(): Boolean {
    if (onlineSong != null) return true
    val scheme = runCatching { Uri.parse(uri).scheme?.lowercase() }.getOrNull()
    return scheme == "http" || scheme == "https" || scheme == "lxqueue"
}

internal fun PersistedWearTrack.toStartupMediaItem(): MediaItem {
    val song = onlineSong ?: legacyOnlineSong()
    if (song != null && !song.isLocal) {
        // Re-wrap online songs as lazy lxqueue:// items so stale/expired HTTP URLs
        // from a previous session resolve fresh on playback instead of failing.
        val lazy = song.toQueueItem()?.withStreamQuality(streamQuality)
        if (lazy != null) return lazy
    }
    return toMediaItem()
}

internal data class RestoredStartupQueue(
    val items: List<MediaItem>,
    val startIndex: Int,
    val startPositionMs: Long,
    val shouldAutoPrepare: Boolean,
    val filteredOfflineOnlineTracks: Boolean,
)

internal fun buildStartupRestoredQueue(
    restored: PersistedWearPlaybackState,
    isNetworkAvailable: Boolean,
    savePlayTime: Boolean,
): RestoredStartupQueue {
    if (restored.queue.isEmpty()) {
        return RestoredStartupQueue(emptyList(), 0, 0L, shouldAutoPrepare = false, filteredOfflineOnlineTracks = false)
    }
    val safeOldIndex = restored.currentIndex.coerceIn(0, restored.queue.lastIndex)
    val oldCurrent = restored.queue[safeOldIndex]
    val oldCurrentOnline = oldCurrent.isOnlineTrack()

    if (!isNetworkAvailable) {
        val localTracks = restored.queue.filterNot { it.isOnlineTrack() }
        val removedAny = localTracks.size != restored.queue.size
        if (localTracks.isEmpty() || oldCurrentOnline) {
            // Offline after playing online songs: never restore/locate stale online tracks.
            return RestoredStartupQueue(
                items = localTracks.map { it.toMediaItem() },
                startIndex = 0,
                startPositionMs = 0L,
                shouldAutoPrepare = false,
                filteredOfflineOnlineTracks = removedAny,
            )
        }
        val newIndex = localTracks.indexOfFirst { it.mediaId == oldCurrent.mediaId }.coerceAtLeast(0)
        val pos = if (savePlayTime) restored.positionMs.coerceAtLeast(0L) else 0L
        return RestoredStartupQueue(
            items = localTracks.map { it.toMediaItem() },
            startIndex = newIndex,
            startPositionMs = pos,
            shouldAutoPrepare = true,
            filteredOfflineOnlineTracks = removedAny,
        )
    }

    val items = restored.queue.map { it.toStartupMediaItem() }
    val pos = if (savePlayTime && !oldCurrentOnline) restored.positionMs.coerceAtLeast(0L) else 0L
    return RestoredStartupQueue(
        items = items,
        startIndex = safeOldIndex,
        startPositionMs = pos,
        shouldAutoPrepare = !oldCurrentOnline,
        filteredOfflineOnlineTracks = false,
    )
}

internal fun MediaItem.toPersistedWearTrack(): PersistedWearTrack? {
    val uriStr = localConfiguration?.uri?.toString() ?: mediaId.takeIf { it.isNotBlank() } ?: return null
    return PersistedWearTrack(
        mediaId = mediaId.ifBlank { uriStr },
        uri = uriStr,
        title = mediaMetadata.title?.toString().orEmpty(),
        artist = mediaMetadata.artist?.toString().orEmpty(),
        album = mediaMetadata.albumTitle?.toString().orEmpty(),
        artworkUri = mediaMetadata.artworkUri?.toString(),
        onlineSong = onlineSong(),
        streamQuality = streamQuality,
    )
}

internal fun parseWearPlayMode(name: String?): WearPlayMode =
    WearPlayMode.entries.firstOrNull { it.name == name } ?: WearPlayMode.ListLoop
