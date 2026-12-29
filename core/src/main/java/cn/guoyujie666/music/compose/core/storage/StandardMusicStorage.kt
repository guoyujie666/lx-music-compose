package cn.guoyujie666.music.compose.core.storage

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Represents an audio track stored in the standard public Music/LX Music directory
 * (or discovered in a legacy app-private directory for backward compatibility).
 */
data class StoredAudioEntry(
    val displayName: String,
    /** Canonical identifier for playback and deletion: `content://` URI on API 29+ or absolute path. */
    val locator: String,
    val contentUri: String? = null,
    val filePath: String? = null,
    val sizeBytes: Long = 0L,
    val lastModifiedMs: Long = 0L,
)

/**
 * Manages downloaded and offline-synced music files in Android's standard public
 * `Music/LX Music/` directory instead of app-private storage.
 *
 * - API 29+ (Android 10+): publishes atomically via [MediaStore.Audio.Media] with
 *   `RELATIVE_PATH = "Music/LX Music/"` and `IS_PENDING`, requiring no
 *   `MANAGE_EXTERNAL_STORAGE` or `WRITE_EXTERNAL_STORAGE` permission.
 * - API 24-28 (Android 7-9): writes to `Environment.DIRECTORY_MUSIC/LX Music` and
 *   invokes [MediaScannerConnection.scanFile] so system and third-party players
 *   immediately discover the track.
 * - Staging temporary files (`.part`, tag rewriting) always live under `cacheDir`
 *   so partial files never pollute the public music library.
 */
@Singleton
class StandardMusicStorage @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    fun stagingDir(tag: String = DEFAULT_STAGING_TAG): File =
        File(context.cacheDir, tag).apply { mkdirs() }

    @Suppress("DEPRECATION")
    fun publicMusicDirectory(): File =
        File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), SUBDIR_NAME)

    /**
     * Atomically publishes [stagedFile] into the standard public `Music/LX Music/` directory.
     */
    @Throws(IOException::class)
    fun publishAudioFile(
        stagedFile: File,
        displayName: String,
        title: String = "",
        artist: String = "",
        mimeType: String? = null,
    ): StoredAudioEntry {
        require(stagedFile.isFile && stagedFile.length() > 0L) { "Staged audio file is missing or empty" }
        require(isValidDisplayName(displayName)) { "Invalid display name: $displayName" }

        val resolvedMime = mimeType?.takeIf(String::isNotBlank) ?: mimeTypeForFileName(displayName)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val published = publishViaMediaStore(stagedFile, displayName, title, artist, resolvedMime)
            if (published != null) return published
        }
        return publishToPublicDirectory(stagedFile, displayName, resolvedMime)
    }

    /**
     * Lists audio tracks in standard `Music/LX Music/`, merging any [legacyDirs] (read-only
     * backward compatibility) and deduplicating by filename with public entries taking precedence.
     */
    fun listStoredAudio(legacyDirs: List<File> = emptyList()): List<StoredAudioEntry> {
        val byName = LinkedHashMap<String, StoredAudioEntry>()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            queryMediaStoreEntries().forEach { entry ->
                byName.putIfAbsent(entry.displayName.lowercase(), entry)
            }
        }

        scanDirectoryEntries(publicMusicDirectory()).forEach { entry ->
            byName.putIfAbsent(entry.displayName.lowercase(), entry)
        }

        legacyDirs.forEach { dir ->
            scanDirectoryEntries(dir).forEach { entry ->
                byName.putIfAbsent(entry.displayName.lowercase(), entry)
            }
        }

        return byName.values.sortedByDescending { it.lastModifiedMs }
    }

    /**
     * Returns true if a non-empty file with [displayName] already exists in `Music/LX Music/`
     * or any of [legacyDirs].
     */
    fun exists(displayName: String, legacyDirs: List<File> = emptyList()): Boolean {
        if (!isValidDisplayName(displayName)) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && existsInMediaStore(displayName)) {
            return true
        }
        val publicFile = File(publicMusicDirectory(), displayName)
        if (publicFile.isFile && publicFile.length() > 0L) return true
        return legacyDirs.any { dir ->
            val legacyFile = File(dir, displayName)
            legacyFile.isFile && legacyFile.length() > 0L
        }
    }

    /**
     * Deletes an entry identified by its [locator] (`content://` URI or absolute file path).
     */
    fun delete(locator: String): Boolean {
        if (locator.isBlank()) return false
        return if (locator.startsWith("content://")) {
            runCatching {
                context.contentResolver.delete(Uri.parse(locator), null, null) > 0
            }.onFailure {
                Log.w(TAG, "Failed to delete MediaStore entry: $locator", it)
            }.getOrDefault(false)
        } else {
            val file = File(locator)
            val deleted = runCatching { file.delete() }.getOrDefault(false)
            if (deleted) {
                runCatching {
                    MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), null, null)
                }
            }
            deleted
        }
    }

    /**
     * Returns a directly readable [File] for [entry], materializing a temporary copy from
     * `ContentResolver` if direct filesystem access is blocked by Scoped Storage.
     */
    fun materializeReadableFile(entry: StoredAudioEntry, cacheTag: String = "wearsync_send"): File? {
        val direct = entry.filePath?.let(::File)
        if (direct != null && direct.isFile && direct.canRead() && direct.length() > 0L) {
            return direct
        }
        val uriStr = entry.contentUri ?: entry.locator.takeIf { it.startsWith("content://") } ?: return null
        val uri = Uri.parse(uriStr)
        val cacheDir = stagingDir(cacheTag)
        val cached = File(cacheDir, entry.displayName)
        if (cached.isFile && cached.length() == entry.sizeBytes && entry.sizeBytes > 0L) {
            return cached
        }
        val tmp = File(cacheDir, ".${entry.displayName}.tmp")
        return try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                BufferedOutputStream(FileOutputStream(tmp), IO_BUFFER_BYTES).use { out ->
                    input.copyTo(out, IO_BUFFER_BYTES)
                }
            } ?: return null
            if (tmp.length() <= 0L) {
                tmp.delete()
                return null
            }
            if (cached.exists()) cached.delete()
            if (tmp.renameTo(cached)) cached else tmp
        } catch (e: Exception) {
            tmp.delete()
            Log.w(TAG, "Failed to materialize content URI $uriStr", e)
            null
        }
    }

    private fun publishViaMediaStore(
        stagedFile: File,
        displayName: String,
        title: String,
        artist: String,
        mimeType: String,
    ): StoredAudioEntry? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val resolver = context.contentResolver
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI

        // Remove any prior identical entry in our target folder so MediaStore does not append "(1)".
        deleteExistingMediaStoreRow(displayName)

        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Audio.Media.MIME_TYPE, mimeType)
            put(MediaStore.Audio.Media.RELATIVE_PATH, PUBLIC_RELATIVE_PATH)
            put(MediaStore.Audio.Media.IS_MUSIC, 1)
            put(MediaStore.Audio.Media.IS_PENDING, 1)
            if (title.isNotBlank()) put(MediaStore.Audio.Media.TITLE, title)
            if (artist.isNotBlank()) put(MediaStore.Audio.Media.ARTIST, artist)
        }

        val insertedUri = runCatching { resolver.insert(collection, values) }
            .onFailure { Log.w(TAG, "MediaStore insert failed for $displayName", it) }
            .getOrNull() ?: return null

        try {
            val outStream = resolver.openOutputStream(insertedUri, "w")
                ?: throw IOException("ContentResolver returned null OutputStream for $insertedUri")
            BufferedInputStream(FileInputStream(stagedFile), IO_BUFFER_BYTES).use { input ->
                BufferedOutputStream(outStream, IO_BUFFER_BYTES).use { output ->
                    input.copyTo(output, IO_BUFFER_BYTES)
                    output.flush()
                }
            }
            val finalizeValues = ContentValues().apply {
                put(MediaStore.Audio.Media.IS_PENDING, 0)
            }
            resolver.update(insertedUri, finalizeValues, null, null)
            val now = System.currentTimeMillis()
            val resolvedPath = queryDataPath(insertedUri)
            return StoredAudioEntry(
                displayName = displayName,
                locator = insertedUri.toString(),
                contentUri = insertedUri.toString(),
                filePath = resolvedPath,
                sizeBytes = stagedFile.length(),
                lastModifiedMs = now,
            )
        } catch (e: Exception) {
            runCatching { resolver.delete(insertedUri, null, null) }
            throw IOException("Failed writing audio to MediaStore: ${e.message}", e)
        }
    }

    @Throws(IOException::class)
    private fun publishToPublicDirectory(
        stagedFile: File,
        displayName: String,
        mimeType: String,
    ): StoredAudioEntry {
        val dir = publicMusicDirectory()
        if (!dir.exists() && !dir.mkdirs() && !dir.isDirectory) {
            throw IOException("Cannot create public music directory: ${dir.absolutePath}")
        }
        val destination = File(dir, displayName)
        val tmpInDest = File(dir, ".${displayName}.part")
        try {
            BufferedInputStream(FileInputStream(stagedFile), IO_BUFFER_BYTES).use { input ->
                BufferedOutputStream(FileOutputStream(tmpInDest), IO_BUFFER_BYTES).use { output ->
                    input.copyTo(output, IO_BUFFER_BYTES)
                    output.flush()
                }
            }
            if (destination.exists()) destination.delete()
            if (!tmpInDest.renameTo(destination)) {
                BufferedInputStream(FileInputStream(tmpInDest), IO_BUFFER_BYTES).use { input ->
                    BufferedOutputStream(FileOutputStream(destination), IO_BUFFER_BYTES).use { output ->
                        input.copyTo(output, IO_BUFFER_BYTES)
                        output.flush()
                    }
                }
                tmpInDest.delete()
            }
        } catch (e: Exception) {
            tmpInDest.delete()
            throw IOException("Failed to publish audio to ${destination.absolutePath}: ${e.message}", e)
        }

        runCatching {
            MediaScannerConnection.scanFile(
                context,
                arrayOf(destination.absolutePath),
                arrayOf(mimeType),
                null,
            )
        }
        return StoredAudioEntry(
            displayName = destination.name,
            locator = destination.absolutePath,
            contentUri = null,
            filePath = destination.absolutePath,
            sizeBytes = destination.length(),
            lastModifiedMs = destination.lastModified().takeIf { it > 0L } ?: System.currentTimeMillis(),
        )
    }

    private fun deleteExistingMediaStoreRow(displayName: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val resolver = context.contentResolver
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.RELATIVE_PATH)
        val selection = "${MediaStore.Audio.Media.DISPLAY_NAME} = ? AND ${MediaStore.Audio.Media.RELATIVE_PATH} LIKE ?"
        val args = arrayOf(displayName, "$PUBLIC_RELATIVE_PREFIX%")
        runCatching {
            resolver.query(collection, projection, selection, args, null)?.use { cursor ->
                while (cursor.moveToNext()) {
                    val rel = cursor.getString(1)
                    if (isTargetRelativePath(rel)) {
                        val rowUri = ContentUris.withAppendedId(collection, cursor.getLong(0))
                        resolver.delete(rowUri, null, null)
                    }
                }
            }
        }
    }

    private fun existsInMediaStore(displayName: String): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        val resolver = context.contentResolver
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.RELATIVE_PATH,
            MediaStore.Audio.Media.SIZE,
        )
        val selection =
            "${MediaStore.Audio.Media.DISPLAY_NAME} = ? AND ${MediaStore.Audio.Media.RELATIVE_PATH} LIKE ? AND ${MediaStore.Audio.Media.IS_PENDING} = 0"
        val args = arrayOf(displayName, "$PUBLIC_RELATIVE_PREFIX%")
        return runCatching {
            resolver.query(collection, projection, selection, args, null)?.use { cursor ->
                while (cursor.moveToNext()) {
                    if (isTargetRelativePath(cursor.getString(1)) && cursor.getLong(2) > 0L) {
                        return@use true
                    }
                }
                false
            } ?: false
        }.getOrDefault(false)
    }

    private fun queryMediaStoreEntries(): List<StoredAudioEntry> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return emptyList()
        val resolver = context.contentResolver
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        @Suppress("DEPRECATION")
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.DATE_MODIFIED,
            MediaStore.Audio.Media.RELATIVE_PATH,
            MediaStore.Audio.Media.DATA,
        )
        val selection = "${MediaStore.Audio.Media.RELATIVE_PATH} LIKE ? AND ${MediaStore.Audio.Media.IS_PENDING} = 0"
        val args = arrayOf("$PUBLIC_RELATIVE_PREFIX%")
        val sort = "${MediaStore.Audio.Media.DATE_MODIFIED} DESC, ${MediaStore.Audio.Media._ID} DESC"

        return runCatching {
            resolver.query(collection, projection, selection, args, sort)?.use { cursor ->
                buildList {
                    while (cursor.moveToNext()) {
                        val rel = cursor.getString(4)
                        if (!isTargetRelativePath(rel)) continue
                        val name = cursor.getString(1)?.takeIf(String::isNotBlank) ?: continue
                        if (!isSupportedAudioFileName(name)) continue
                        val size = cursor.getLong(2)
                        if (size <= 0L) continue
                        val id = cursor.getLong(0)
                        val modifiedSec = cursor.getLong(3)
                        val dataPath = cursor.getString(5)?.takeIf(String::isNotBlank)
                        val uri = ContentUris.withAppendedId(collection, id).toString()
                        add(
                            StoredAudioEntry(
                                displayName = name,
                                locator = uri,
                                contentUri = uri,
                                filePath = dataPath,
                                sizeBytes = size,
                                lastModifiedMs = if (modifiedSec > 0L) modifiedSec * 1000L else 0L,
                            ),
                        )
                    }
                }
            } ?: emptyList()
        }.onFailure {
            Log.w(TAG, "Failed querying MediaStore for $PUBLIC_RELATIVE_PATH", it)
        }.getOrDefault(emptyList())
    }

    @Suppress("DEPRECATION")
    private fun queryDataPath(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(MediaStore.Audio.Media.DATA), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0)?.takeIf(String::isNotBlank) else null
        }
    }.getOrNull()

    private fun scanDirectoryEntries(directory: File): List<StoredAudioEntry> {
        if (!directory.exists() || !directory.isDirectory) return emptyList()
        return directory.listFiles()
            ?.asSequence()
            ?.filter { file ->
                file.isFile &&
                    !file.name.startsWith(".") &&
                    !file.name.endsWith(".part") &&
                    file.length() > 0L &&
                    isSupportedAudioFileName(file.name)
            }
            ?.map { file ->
                StoredAudioEntry(
                    displayName = file.name,
                    locator = file.absolutePath,
                    contentUri = null,
                    filePath = file.absolutePath,
                    sizeBytes = file.length(),
                    lastModifiedMs = file.lastModified(),
                )
            }
            ?.toList()
            ?: emptyList()
    }

    companion object {
        private const val TAG = "StandardMusicStorage"
        private const val DEFAULT_STAGING_TAG = "download_tmp"
        private const val IO_BUFFER_BYTES = 64 * 1024

        const val SUBDIR_NAME = "LX Music"
        const val PUBLIC_RELATIVE_PREFIX: String = "Music/$SUBDIR_NAME"
        const val PUBLIC_RELATIVE_PATH: String = "$PUBLIC_RELATIVE_PREFIX/"

        private val AUDIO_EXTENSIONS = setOf("mp3", "flac", "wav", "ape", "ogg", "m4a", "aac", "wma", "opus")

        fun isValidDisplayName(displayName: String): Boolean {
            val trimmed = displayName.trim()
            return trimmed.isNotEmpty() &&
                trimmed != "." &&
                trimmed != ".." &&
                '/' !in trimmed &&
                '\\' !in trimmed
        }

        fun isTargetRelativePath(relativePath: String?): Boolean {
            val normalized = relativePath?.trim()?.trim('/')?.replace('\\', '/') ?: return false
            return normalized.equals(PUBLIC_RELATIVE_PREFIX, ignoreCase = true)
        }

        fun isSupportedAudioFileName(fileName: String): Boolean {
            if (fileName.startsWith(".") || fileName.endsWith(".part", ignoreCase = true)) return false
            val ext = fileName.substringAfterLast('.', "").lowercase()
            return ext in AUDIO_EXTENSIONS
        }

        fun mimeTypeForFileName(fileName: String): String = when (fileName.substringAfterLast('.', "").lowercase()) {
            "mp3" -> "audio/mpeg"
            "flac" -> "audio/flac"
            "m4a", "aac" -> "audio/mp4"
            "ogg" -> "audio/ogg"
            "wav" -> "audio/wav"
            "opus" -> "audio/opus"
            "wma" -> "audio/x-ms-wma"
            "ape" -> "audio/x-ape"
            else -> "audio/mpeg"
        }
    }
}
