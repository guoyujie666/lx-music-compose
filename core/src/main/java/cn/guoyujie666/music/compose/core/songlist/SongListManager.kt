package cn.guoyujie666.music.compose.core.songlist

import android.content.Context
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.canonicalizeSodaAlias
import cn.guoyujie666.music.compose.core.model.canonicalizeSodaList
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class UserSongList(
    val id: String,
    val name: String,
    val source: String? = null,
    val sourceListId: String? = null
)

@Singleton
class SongListManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val prefs = context.getSharedPreferences("lx_songlists", Context.MODE_PRIVATE)
    private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true; isLenient = true }
    private val userListSerializer = ListSerializer(UserSongList.serializer())
    private val musicListSerializer = ListSerializer(MusicInfo.serializer())

    private val lock = Any()
    private data class SongListSnapshot(
        val songs: List<MusicInfo>,
        val songIds: Set<String>,
    )
    private val listCache = ConcurrentHashMap<String, SongListSnapshot>()

    private val _lists = MutableStateFlow<List<UserSongList>>(emptyList())
    val lists: StateFlow<List<UserSongList>> = _lists.asStateFlow()

    /** Incremented on every songs change so UI can react. */
    private val _songsVersion = MutableStateFlow(0L)
    val songsVersion: StateFlow<Long> = _songsVersion.asStateFlow()

    private fun bumpSongs() {
        _songsVersion.update { it + 1L }
    }

    init {
        loadLists()
    }

    // ── List metadata ──────────────────────────────────────────

    private fun loadLists() {
        synchronized(lock) {
            try {
                val jsonStr = prefs.getString("list_meta", null) ?: return
                val list = json.decodeFromString(userListSerializer, jsonStr)
                _lists.value = list.filter { it.id.isNotBlank() && it.id != "default" && it.id != "love" }
                    .distinctBy { it.id }
            } catch (_: Exception) {}
        }
    }

    private fun saveListsLocked(lists: List<UserSongList>) {
        try {
            val jsonStr = json.encodeToString(userListSerializer, lists)
            prefs.edit().putString("list_meta", jsonStr).apply()
        } catch (_: Exception) {}
    }

    fun createList(name: String, source: String? = null, sourceListId: String? = null): UserSongList {
        val list = UserSongList("user_${UUID.randomUUID()}", name, source, sourceListId)
        synchronized(lock) {
            val next = _lists.value + list
            _lists.value = next
            saveListsLocked(next)
            bumpSongs()
        }
        return list
    }

    /** Merge an imported user list under its stable backup ID. */
    fun importList(id: String, name: String, songs: List<MusicInfo>) {
        if (id.isBlank() || id == "default" || id == "love") return
        synchronized(lock) {
            val existing = getSongsLocked(id)
            val existingIds = existing.mapTo(mutableSetOf()) { it.id }
            val added = songs.canonicalizeSodaList().filter { existingIds.add(it.id) }
            if (added.isNotEmpty()) saveSongsLocked(id, existing + added)
            val currentLists = _lists.value
            if (currentLists.none { it.id == id }) {
                val next = currentLists + UserSongList(id, name.ifBlank { "Imported" })
                _lists.value = next
                saveListsLocked(next)
            }
            if (added.isNotEmpty()) bumpSongs()
        }
    }

    fun deleteList(id: String) {
        synchronized(lock) {
            val next = _lists.value.filterNot { it.id == id }
            _lists.value = next
            saveListsLocked(next)
            listCache.remove(id)
            prefs.edit().remove("songs_$id").apply()
            bumpSongs()
        }
    }

    fun renameList(id: String, name: String) {
        synchronized(lock) {
            val next = _lists.value.map { if (it.id == id) it.copy(name = name) else it }
            _lists.value = next
            saveListsLocked(next)
        }
    }

    // ── Songs in a list ────────────────────────────────────────

    fun getSongs(listId: String): List<MusicInfo> {
        listCache[listId]?.let { return it.songs }
        return synchronized(lock) { getSnapshotLocked(listId).songs }
    }

    private fun getSnapshotLocked(listId: String): SongListSnapshot {
        listCache[listId]?.let { return it }
        val loaded = try {
            val jsonStr = prefs.getString("songs_$listId", null)
            if (jsonStr == null) emptyList()
            else json.decodeFromString(musicListSerializer, jsonStr).canonicalizeSodaList()
        } catch (_: Exception) {
            emptyList()
        }
        val snapshot = SongListSnapshot(
            songs = loaded,
            songIds = loaded.mapTo(HashSet(loaded.size)) { it.id },
        )
        listCache[listId] = snapshot
        return snapshot
    }

    private fun getSongsLocked(listId: String): List<MusicInfo> = getSnapshotLocked(listId).songs

    fun saveSongs(listId: String, songs: List<MusicInfo>) {
        synchronized(lock) {
            saveSongsLocked(listId, songs)
        }
    }

    private fun saveSongsLocked(listId: String, songs: List<MusicInfo>) {
        val immutableSongs = songs.canonicalizeSodaList()
        listCache[listId] = SongListSnapshot(
            songs = immutableSongs,
            songIds = immutableSongs.mapTo(HashSet(immutableSongs.size)) { it.id },
        )
        try {
            val jsonStr = json.encodeToString(musicListSerializer, immutableSongs)
            prefs.edit().putString("songs_$listId", jsonStr).apply()
        } catch (_: Exception) {}
    }

    fun addSong(listId: String, song: MusicInfo): Boolean {
        synchronized(lock) {
            val canonical = song.canonicalizeSodaAlias()
            val existing = getSnapshotLocked(listId)
            if (canonical.id in existing.songIds) return false
            val updated = ArrayList<MusicInfo>(existing.songs.size + 1).apply {
                addAll(existing.songs)
                add(canonical)
            }
            saveSongsLocked(listId, updated)
            bumpSongs()
            return true
        }
    }

    fun removeSong(listId: String, songId: String) {
        synchronized(lock) {
            val existing = getSnapshotLocked(listId)
            if (songId !in existing.songIds) return
            val updated = existing.songs.filterNot { it.id == songId }
            saveSongsLocked(listId, updated)
            bumpSongs()
        }
    }

    fun removeSongs(listId: String, songIds: Set<String>) {
        if (songIds.isEmpty()) return
        synchronized(lock) {
            val existing = getSnapshotLocked(listId)
            val updated = existing.songs.filterNot { it.id in songIds }
            if (updated.size == existing.songs.size) return
            saveSongsLocked(listId, updated)
            bumpSongs()
        }
    }

    fun moveSong(fromListId: String, toListId: String, song: MusicInfo): Boolean {
        if (toListId == fromListId) return false
        synchronized(lock) {
            val canonical = song.canonicalizeSodaAlias()
            val fromSnap = getSnapshotLocked(fromListId)
            if (canonical.id !in fromSnap.songIds) return false
            val toSnap = getSnapshotLocked(toListId)
            if (canonical.id in toSnap.songIds) return false
            saveSongsLocked(fromListId, fromSnap.songs.filterNot { it.id == canonical.id })
            saveSongsLocked(toListId, toSnap.songs + canonical)
            bumpSongs()
            return true
        }
    }

    /** Replace all songs in a list (for reorder / bulk update). */
    fun setSongs(listId: String, songs: List<MusicInfo>) {
        synchronized(lock) {
            saveSongsLocked(listId, songs)
            bumpSongs()
        }
    }

    fun containsSong(listId: String, songId: String): Boolean {
        listCache[listId]?.let { return songId in it.songIds }
        return synchronized(lock) { songId in getSnapshotLocked(listId).songIds }
    }
}
