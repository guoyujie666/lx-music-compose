package cn.guoyujie666.music.compose.wear.lyrics

import cn.guoyujie666.music.compose.core.model.LyricInfo
import cn.guoyujie666.music.compose.core.model.LyricInfoSave
import java.io.File
import java.util.UUID
import kotlinx.serialization.json.Json

/** Small, best-effort cache of the original lyrics, including translations and word timing. */
internal class RecentLyricsCache(
    baseDir: File,
    subDir: String = "recent-lyrics",
    private val maxEntries: Int = 16,
) {
    private val directory = File(baseDir, subDir)
    private fun file(key: String) = File(directory, UUID.nameUUIDFromBytes(key.toByteArray()).toString())

    fun read(key: String): LyricInfo? = runCatching {
        val entry = file(key)
        if (entry.length() !in 1..MAX_LYRIC_BYTES.toLong()) return null
        Json.decodeFromString(LyricInfoSave.serializer(), entry.readText()).takeIf { it.id == key }?.lyrics
    }.getOrNull()

    @Synchronized
    fun write(key: String, info: LyricInfo) {
        runCatching {
            val bytes = Json.encodeToString(LyricInfoSave.serializer(), LyricInfoSave(key, info)).toByteArray()
            if (bytes.size > MAX_LYRIC_BYTES) return
            directory.mkdirs()
            val entry = file(key)
            val temp = File(directory, "pending")
            temp.writeBytes(bytes)
            if (!temp.renameTo(entry)) return
            directory.listFiles().orEmpty().filter { it != entry }
                .sortedByDescending { it.lastModified() }.drop((maxEntries - 1).coerceAtLeast(1)).forEach { it.delete() }
        }
    }

    @Synchronized
    fun delete(key: String) {
        runCatching { file(key).delete() }
    }
}
