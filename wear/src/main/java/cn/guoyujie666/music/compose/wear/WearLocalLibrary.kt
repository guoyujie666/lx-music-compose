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

internal data class WearLocalTrack(val uri: Uri, val track: WearTrack) {
    fun toMediaItem(): MediaItem = MediaItem.Builder()
        .setMediaId(uri.toString())
        .setUri(uri)
        .setMediaMetadata(MediaMetadata.Builder().setTitle(track.title).setArtist(track.artist).build())
        .build()
}

internal sealed interface WearLocalLibraryState {
    data object PermissionRequired : WearLocalLibraryState
    data object Loading : WearLocalLibraryState
    data object ReadFailed : WearLocalLibraryState
    data class Loaded(val tracks: List<WearLocalTrack>) : WearLocalLibraryState
}

internal fun wearAudioReadPermission(sdk: Int): String = if (sdk >= Build.VERSION_CODES.TIRAMISU) {
    Manifest.permission.READ_MEDIA_AUDIO
} else {
    Manifest.permission.READ_EXTERNAL_STORAGE
}

internal suspend fun readWearLocalMusic(resolver: ContentResolver): List<WearLocalTrack> = withContext(Dispatchers.IO) {
    val table = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
    val columns = arrayOf(
        MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE,
        MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.DISPLAY_NAME,
    )
    val cursor = resolver.query(
        table, columns,
        "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.IS_PENDING} = 0",
        null, "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC, ${MediaStore.Audio.Media._ID} ASC",
    ) ?: throw IOException("MediaStore returned no cursor")
    cursor.use {
        buildList {
            while (cursor.moveToNext()) {
                val name = cleanMediaText(cursor.getString(1)) ?: cleanMediaText(cursor.getString(3))
                    ?: continue
                add(
                    WearLocalTrack(
                        ContentUris.withAppendedId(table, cursor.getLong(0)),
                        WearTrack(name, cleanMediaText(cursor.getString(2)).orEmpty()),
                    ),
                )
            }
        }
    }
}

private fun cleanMediaText(value: String?): String? = value?.trim()?.takeIf {
    it.isNotEmpty() && !it.equals(MediaStore.UNKNOWN_STRING, ignoreCase = true)
}
