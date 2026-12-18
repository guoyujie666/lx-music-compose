package cn.guoyujie666.music.compose.wear.filepicker

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import java.io.File

internal enum class WearFileFilter(val extensions: Set<String>) {
    All(emptySet()),
    Scripts(setOf("js")),
    Backups(setOf("lxmc", "json")),
    Audio(setOf("mp3", "flac", "wav", "ogg", "m4a", "aac", "opus", "ape")),
}

internal enum class WearFilePickerMode {
    SelectFile,
    SelectDirectory,
}

internal data class WearStorageRoot(
    val id: String,
    val label: String,
    val directory: File,
    val requiresAllFilesAccess: Boolean = false,
)

internal data class WearFileEntry(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val sizeBytes: Long = 0L,
)

internal class WearFileRepository(private val context: Context) {

    fun hasAllFilesAccess(write: Boolean = false): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) return Environment.isExternalStorageManager()
        val permission = if (write) Manifest.permission.WRITE_EXTERNAL_STORAGE else Manifest.permission.READ_EXTERNAL_STORAGE
        return context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    }

    fun ensureAppSubdir(name: String): File {
        val base = context.getExternalFilesDir(null) ?: context.filesDir
        return File(base, name).apply { mkdirs() }
    }

    fun roots(): List<WearStorageRoot> = buildList {
        add(WearStorageRoot("app_music", "Music", ensureAppSubdir("Music")))
        add(WearStorageRoot("app_scripts", "Scripts", ensureAppSubdir("Scripts")))
        add(WearStorageRoot("app_backups", "Backups", ensureAppSubdir("Backups")))
        val sharedRoot = Environment.getExternalStorageDirectory()
        if (sharedRoot != null) {
            val sharedDownload = File(sharedRoot, Environment.DIRECTORY_DOWNLOADS)
            val sharedMusic = File(sharedRoot, Environment.DIRECTORY_MUSIC)
            add(
                WearStorageRoot(
                    id = "shared_download",
                    label = "Download",
                    directory = sharedDownload,
                    requiresAllFilesAccess = true,
                ),
            )
            add(
                WearStorageRoot(
                    id = "shared_music",
                    label = "Shared Music",
                    directory = sharedMusic,
                    requiresAllFilesAccess = true,
                ),
            )
            add(
                WearStorageRoot(
                    id = "shared_root",
                    label = "Storage",
                    directory = sharedRoot,
                    requiresAllFilesAccess = true,
                ),
            )
        }
    }

    fun listDirectory(directory: File, filter: WearFileFilter, mode: WearFilePickerMode): List<WearFileEntry> {
        return listFilesInDirectory(directory, filter, mode)
    }
}

internal fun listFilesInDirectory(
    directory: File,
    filter: WearFileFilter,
    mode: WearFilePickerMode,
): List<WearFileEntry> {
    if (!directory.exists() || !directory.isDirectory) return emptyList()
    val children = directory.listFiles() ?: return emptyList()
    return children
        .asSequence()
        .filter { !it.name.startsWith(".") }
        .filter { file ->
            when {
                file.isDirectory -> true
                mode == WearFilePickerMode.SelectDirectory -> false
                filter.extensions.isEmpty() -> true
                else -> file.extension.lowercase() in filter.extensions
            }
        }
        .sortedWith(
            compareByDescending<File> { it.isDirectory }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name },
        )
        .map { file ->
            WearFileEntry(
                name = file.name,
                path = file.absolutePath,
                isDirectory = file.isDirectory,
                sizeBytes = if (file.isFile) file.length().coerceAtLeast(0L) else 0L,
            )
        }
        .toList()
}

internal fun formatFileSize(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return "%.1f KB".format(kb)
    val mb = kb / 1024.0
    return "%.1f MB".format(mb)
}
