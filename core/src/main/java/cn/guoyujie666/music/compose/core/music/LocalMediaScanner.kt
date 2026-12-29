package cn.guoyujie666.music.compose.core.music

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import cn.guoyujie666.music.compose.core.model.KnownSources
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.MusicInfoMetaLocal
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Scans device storage for local audio files.
 *
 * Ported from src/core/music/local/.
 * Uses Android MediaStore to discover music files (including tracks in the standard
 * public Music/LX Music directory on Android 10+ Scoped Storage).
 */
@Singleton
class LocalMediaScanner @Inject constructor(
    @ApplicationContext private val context: Context
) {
    data class ScanResult(
        val files: List<MusicInfo>,
        val totalCount: Int = 0
    )

    /**
     * Scan all audio files on the device using MediaStore.
     */
    fun scanAll(): List<MusicInfo> {
        val results = mutableListOf<MusicInfo>()
        val contentResolver: ContentResolver = context.contentResolver

        @Suppress("DEPRECATION")
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DATA,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.MIME_TYPE
        )

        val uri: Uri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val selection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.IS_PENDING} = 0"
        } else {
            "${MediaStore.Audio.Media.IS_MUSIC} != 0"
        }
        val sortOrder = "${MediaStore.Audio.Media.TITLE} ASC"

        try {
            contentResolver.query(uri, projection, selection, null, sortOrder)?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val dataCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATA)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val title = cursor.getString(titleCol)?.takeIf(String::isNotBlank) ?: "Unknown"
                    val artist = cursor.getString(artistCol)?.takeIf(String::isNotBlank) ?: "Unknown Artist"
                    val album = cursor.getString(albumCol)?.takeIf(String::isNotBlank) ?: "Unknown Album"
                    val durationMs = cursor.getLong(durationCol).coerceAtLeast(0L)
                    val contentUri = ContentUris.withAppendedId(uri, id).toString()
                    val filePath = if (dataCol >= 0) {
                        cursor.getString(dataCol)?.takeIf(String::isNotBlank) ?: contentUri
                    } else {
                        contentUri
                    }
                    val displayName = cursor.getString(nameCol) ?: title
                    val ext = displayName.substringAfterLast('.', "mp3")

                    val interval = formatDuration(durationMs)

                    val musicInfo = MusicInfo(
                        id = "local_$id",
                        name = title,
                        singer = artist,
                        source = KnownSources.LOCAL,
                        interval = interval,
                        meta = MusicInfoMetaLocal(
                            songId = filePath,
                            albumName = album,
                            picUrl = null,
                            filePath = filePath,
                            ext = ext
                        )
                    )
                    results.add(musicInfo)
                }
            }
        } catch (_: Exception) {
            // Permission denied or MediaStore unavailable
        }

        return results
    }

    /**
     * Scan a specific directory for audio files.
     */
    fun scanDirectory(path: String): List<MusicInfo> {
        val dir = java.io.File(path)
        if (!dir.exists() || !dir.isDirectory) return emptyList()

        return dir.listFiles()
            ?.filter { it.isFile && !it.name.startsWith(".") && it.length() > 0L && isAudioFile(it.name) }
            ?.map { file ->
                val name = file.nameWithoutExtension
                MusicInfo(
                    id = "local_${file.absolutePath.hashCode()}",
                    name = name,
                    singer = "Unknown Artist",
                    source = KnownSources.LOCAL,
                    meta = MusicInfoMetaLocal(
                        songId = file.absolutePath,
                        albumName = "",
                        picUrl = null,
                        filePath = file.absolutePath,
                        ext = file.extension
                    )
                )
            } ?: emptyList()
    }

    private fun isAudioFile(name: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase()
        return ext in AudioExtensions
    }

    private fun formatDuration(ms: Long): String {
        val seconds = ms / 1000
        val m = seconds / 60
        val s = seconds % 60
        return "${m.toString().padStart(2, '0')}:${s.toString().padStart(2, '0')}"
    }

    companion object {
        private val AudioExtensions = setOf(
            "mp3", "flac", "wav", "ape", "ogg", "m4a", "aac", "wma", "opus"
        )
    }
}
