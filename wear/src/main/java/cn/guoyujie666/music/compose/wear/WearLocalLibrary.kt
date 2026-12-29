package cn.guoyujie666.music.compose.wear

import android.Manifest
import android.content.ContentResolver
import android.content.ContentUris
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal enum class WearLocalGroupMode {
    All,
    Folder,
    Artist,
    Album,
}

internal data class WearLocalTrack(
    val uri: Uri,
    val track: WearTrack,
    val album: String = "",
    val folder: String = "",
    val durationMs: Long = 0L,
    val sizeBytes: Long? = null,
    val modifiedSeconds: Long? = null,
    val generationModified: Long? = null,
) {
    val qualitySource: WearLocalAudioSource
        get() = WearLocalAudioSource(uri.toString(), sizeBytes, modifiedSeconds, generationModified)

    fun toMediaItem(): MediaItem {
        val artwork = track.artworkUri?.takeIf(String::isNotBlank)?.let(Uri::parse) ?: uri
        return MediaItem.Builder()
            .setMediaId(uri.toString())
            .setUri(uri)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(track.title)
                    .setArtist(track.artist)
                    .setAlbumTitle(album)
                    .setArtworkUri(artwork)
                    .build(),
            )
            .build()
    }
}

internal data class WearLocalGroup(
    val key: String,
    val title: String,
    val tracks: List<WearLocalTrack>,
)

internal sealed interface WearLocalLibraryState {
    data object PermissionRequired : WearLocalLibraryState
    data object Loading : WearLocalLibraryState
    data object ReadFailed : WearLocalLibraryState
    data class Loaded(val tracks: List<WearLocalTrack>) : WearLocalLibraryState
}

internal fun wearAudioReadPermission(): String = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
    Manifest.permission.READ_MEDIA_AUDIO
} else {
    Manifest.permission.READ_EXTERNAL_STORAGE
}

internal fun extractFolderName(relativePath: String?): String {
    val cleaned = relativePath?.trim()?.trim('/')?.takeIf { it.isNotEmpty() } ?: return ""
    return cleaned.substringAfterLast('/').ifBlank { cleaned }
}

internal fun groupLocalTracks(
    tracks: List<WearLocalTrack>,
    mode: WearLocalGroupMode,
    unknownLabel: String,
): List<WearLocalGroup> {
    if (mode == WearLocalGroupMode.All) return emptyList()
    val grouped = tracks.groupBy { entry ->
        val raw = when (mode) {
            WearLocalGroupMode.Folder -> entry.folder
            WearLocalGroupMode.Artist -> entry.track.artist
            WearLocalGroupMode.Album -> entry.album
            WearLocalGroupMode.All -> ""
        }
        raw.trim().ifEmpty { unknownLabel }
    }
    return grouped.entries
        .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.key })
        .map { (name, list) -> WearLocalGroup(key = "${mode.name}:$name", title = name, tracks = list) }
}

internal suspend fun readWearLocalMusic(resolver: ContentResolver): List<WearLocalTrack> = withContext(Dispatchers.IO) {
    val table = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
    // Before Q, DATA points to the file itself and MediaStore has no pending rows.
    @Suppress("DEPRECATION")
    val pathColumn = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        MediaStore.Audio.Media.RELATIVE_PATH
    } else {
        MediaStore.Audio.Media.DATA
    }
    val selection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.IS_PENDING} = 0"
    } else {
        "${MediaStore.Audio.Media.IS_MUSIC} != 0"
    }
    val columns = arrayOf(
        MediaStore.Audio.Media._ID,
        MediaStore.Audio.Media.TITLE,
        MediaStore.Audio.Media.ARTIST,
        MediaStore.Audio.Media.DISPLAY_NAME,
        MediaStore.Audio.Media.ALBUM,
        pathColumn,
        MediaStore.Audio.Media.DURATION,
        MediaStore.MediaColumns.SIZE,
        MediaStore.MediaColumns.DATE_MODIFIED,
    ) + if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        arrayOf(MediaStore.MediaColumns.GENERATION_MODIFIED)
    } else emptyArray()
    val cursor = resolver.query(
        table, columns, selection,
        null, "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC, ${MediaStore.Audio.Media._ID} ASC",
    ) ?: throw IOException("MediaStore returned no cursor")
    cursor.use {
        buildList {
            while (cursor.moveToNext()) {
                val name = cleanMediaText(cursor.getString(1)) ?: cleanMediaText(cursor.getString(3))
                    ?: continue
                val artist = cleanMediaText(cursor.getString(2)).orEmpty()
                val album = cleanMediaText(cursor.getString(4)).orEmpty()
                val path = cursor.getString(5)
                val folder = extractFolderName(
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) path else path?.substringBeforeLast('/', ""),
                )
                val duration = cursor.getLong(6).coerceAtLeast(0L)
                val uri = ContentUris.withAppendedId(table, cursor.getLong(0))
                val uriStr = uri.toString()
                add(
                    WearLocalTrack(
                        uri = uri,
                        track = WearTrack(name, artist, artworkUri = uriStr, mediaId = uriStr),
                        album = album,
                        folder = folder,
                        durationMs = duration,
                        sizeBytes = cursor.getLong(7).takeIf { it > 0L },
                        modifiedSeconds = cursor.getLong(8).takeIf { it > 0L },
                        generationModified = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            cursor.getLong(9).takeIf { it > 0L }
                        } else null,
                    ),
                )
            }
        }
    }
}

private fun cleanMediaText(value: String?): String? = value?.trim()?.takeIf {
    it.isNotEmpty() && !it.equals(MediaStore.UNKNOWN_STRING, ignoreCase = true)
}
