package cn.guoyujie666.music.compose.wear.library

import android.content.Context
import android.net.Uri
import cn.guoyujie666.music.compose.core.backup.BackupManager
import cn.guoyujie666.music.compose.core.model.ListIds
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.setting.SettingsManager
import cn.guoyujie666.music.compose.core.songlist.SongListManager
import cn.guoyujie666.music.compose.core.songlist.UserSongList
import cn.guoyujie666.music.compose.wear.R
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun trialSongsAfterPlay(songs: List<MusicInfo>, song: MusicInfo, atTop: Boolean): List<MusicInfo> {
    val rest = songs.filterNot { it.id == song.id }
    return if (atTop) listOf(song) + rest else rest + song
}

@Singleton
internal class WearLibraryController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val songListManager: SongListManager,
    private val backupManager: BackupManager,
    private val settingsManager: SettingsManager,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val snapshotLock = Any()
    // JSON decoding of every playlist must not run synchronously during Activity
    // injection. The combined flow emits the initial snapshot on Default.
    private val _uiState = MutableStateFlow(WearLibraryUiState(isLoading = true))
    val uiState: StateFlow<WearLibraryUiState> = _uiState.asStateFlow()

    init {
        scope.launch {
            combine(songListManager.lists, songListManager.songsVersion) { _, _ -> Unit }
                .collect { refreshNow() }
        }
    }

    private fun buildSnapshot(): WearLibraryUiState {
        val defaultSongs = songListManager.getSongs(ListIds.DEFAULT)
        val loveSongs = songListManager.getSongs(ListIds.LOVE)
        val userLists = songListManager.lists.value

        val songsMap = LinkedHashMap<String, List<MusicInfo>>()
        songsMap[ListIds.DEFAULT] = defaultSongs
        songsMap[ListIds.LOVE] = loveSongs

        val summaries = mutableListOf(
            WearPlaylistSummary(
                id = ListIds.DEFAULT,
                name = context.getString(R.string.playlist_default_name),
                songCount = defaultSongs.size,
                isBuiltIn = true,
                coverUri = defaultSongs.firstOrNull()?.artworkUriOrNull(),
            ),
            WearPlaylistSummary(
                id = ListIds.LOVE,
                name = context.getString(R.string.playlist_love_name),
                songCount = loveSongs.size,
                isBuiltIn = true,
                coverUri = loveSongs.firstOrNull()?.artworkUriOrNull(),
            ),
        )

        for (userList in userLists) {
            val songs = songListManager.getSongs(userList.id)
            songsMap[userList.id] = songs
            summaries.add(
                WearPlaylistSummary(
                    id = userList.id,
                    name = userList.name,
                    songCount = songs.size,
                    isBuiltIn = false,
                    coverUri = songs.firstOrNull()?.artworkUriOrNull(),
                    source = userList.source,
                ),
            )
        }

        return WearLibraryUiState(
            playlists = summaries,
            songsByListId = songsMap,
            lovedSongIds = loveSongs.mapTo(mutableSetOf()) { it.id },
        )
    }

    // Serialize snapshot builds/publication so an older background read cannot
    // publish after a newer immediate refresh following a user mutation.
    private fun refreshNow() = synchronized(snapshotLock) {
        _uiState.value = buildSnapshot()
    }

    fun createPlaylist(name: String): UserSongList? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return null
        val created = songListManager.createList(trimmed)
        refreshNow()
        return created
    }

    fun renamePlaylist(listId: String, newName: String): Boolean {
        val trimmed = newName.trim()
        if (isBuiltInListId(listId) || trimmed.isEmpty()) return false
        songListManager.renameList(listId, trimmed)
        refreshNow()
        return true
    }

    fun deletePlaylist(listId: String): Boolean {
        if (isBuiltInListId(listId)) return false
        songListManager.deleteList(listId)
        refreshNow()
        return true
    }

    fun toggleLove(song: MusicInfo): Boolean {
        val currentlyLoved = songListManager.containsSong(ListIds.LOVE, song.id)
        if (currentlyLoved) {
            songListManager.removeSong(ListIds.LOVE, song.id)
        } else {
            songListManager.addSong(ListIds.LOVE, song)
        }
        refreshNow()
        return !currentlyLoved
    }

    fun trialQueue(song: MusicInfo, atTop: Boolean): List<MusicInfo> =
        trialSongsAfterPlay(songListManager.getSongs(ListIds.DEFAULT), song, atTop)

    fun recordTrialPlay(song: MusicInfo, atTop: Boolean) {
        val current = songListManager.getSongs(ListIds.DEFAULT)
        val updated = trialSongsAfterPlay(current, song, atTop)
        if (updated != current) {
            songListManager.setSongs(ListIds.DEFAULT, updated)
            refreshNow()
        }
    }

    fun addSongsToPlaylist(targetListId: String, songs: List<MusicInfo>): Int {
        if (songs.isEmpty()) return 0
        val existing = songListManager.getSongs(targetListId)
        val existingIds = existing.mapTo(mutableSetOf()) { it.id }
        val toAdd = songs.filter { existingIds.add(it.id) }
        if (toAdd.isNotEmpty()) {
            songListManager.setSongs(targetListId, existing + toAdd)
            refreshNow()
        }
        return toAdd.size
    }

    fun moveSongs(fromListId: String, toListId: String, songs: List<MusicInfo>): Int {
        if (fromListId == toListId || songs.isEmpty()) return 0
        val movedIds = songs.mapTo(mutableSetOf()) { it.id }
        addSongsToPlaylist(toListId, songs)
        songListManager.removeSongs(fromListId, movedIds)
        refreshNow()
        return movedIds.size
    }

    fun removeSong(listId: String, songId: String) {
        songListManager.removeSong(listId, songId)
        refreshNow()
    }

    fun removeSongs(listId: String, songIds: Set<String>) {
        if (songIds.isEmpty()) return
        songListManager.removeSongs(listId, songIds)
        refreshNow()
    }

    fun sortPlaylist(listId: String, field: WearSortField, order: WearSortOrder) {
        val current = songListManager.getSongs(listId)
        val sorted = sortPlaylistSongs(current, field, order)
        songListManager.setSongs(listId, sorted)
        refreshNow()
    }

    fun saveReorderedSongs(listId: String, reordered: List<MusicInfo>) {
        songListManager.setSongs(listId, reordered)
        refreshNow()
    }

    fun cleanDuplicates(listId: String, indicesToRemove: Set<Int>): Int {
        if (indicesToRemove.isEmpty()) return 0
        val current = songListManager.getSongs(listId)
        val cleaned = removeDuplicateIndices(current, indicesToRemove)
        val removedCount = current.size - cleaned.size
        if (removedCount > 0) {
            songListManager.setSongs(listId, cleaned)
            refreshNow()
        }
        return removedCount
    }

    suspend fun exportBackup(
        kind: WearBackupKind,
        directory: File,
        singleListId: String? = null,
    ): WearBackupActionResult = withContext(Dispatchers.IO) {
        runCatching {
            if (!directory.exists()) directory.mkdirs()
            val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val suffix = when (kind) {
                WearBackupKind.AllData -> "all_data"
                WearBackupKind.AllLists -> "playlists"
                WearBackupKind.SingleList -> "playlist_${singleListId ?: "part"}"
                WearBackupKind.SettingsOnly -> "settings"
            }
            val safeSuffix = suffix.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(32)
            val targetFile = File(directory, "lx_music_${safeSuffix}_$timestamp.lxmc")
            val uri = Uri.fromFile(targetFile)
            val defaultSongs = songListManager.getSongs(ListIds.DEFAULT)
            val ok = when (kind) {
                WearBackupKind.AllData -> {
                    val settings = settingsManager.settingsFlow.first()
                    backupManager.exportAllData(uri, settings, defaultSongs)
                }
                WearBackupKind.AllLists -> {
                    backupManager.exportAllLists(uri, defaultSongs)
                }
                WearBackupKind.SingleList -> {
                    val targetId = singleListId ?: ListIds.DEFAULT
                    val listName = _uiState.value.summaryOf(targetId)?.name ?: targetId
                    val songs = songListManager.getSongs(targetId)
                    backupManager.exportSingleList(uri, targetId, listName, songs)
                }
                WearBackupKind.SettingsOnly -> {
                    val settings = settingsManager.settingsFlow.first()
                    backupManager.exportSettings(uri, settings)
                }
            }
            if (ok && targetFile.exists() && targetFile.length() > 0L) {
                WearBackupActionResult(success = true, fileName = targetFile.name)
            } else {
                WearBackupActionResult(success = false, errorDetail = "Export write failed")
            }
        }.getOrElse { error ->
            WearBackupActionResult(success = false, errorDetail = error.message)
        }
    }

    suspend fun importBackup(
        file: File,
        singleListDestination: String? = null,
    ): WearBackupActionResult = withContext(Dispatchers.IO) {
        runCatching {
            if (!file.exists() || !file.isFile) {
                return@withContext WearBackupActionResult(success = false, errorDetail = "File not found")
            }
            val uri = Uri.fromFile(file)
            val (settings, listsResult) = if (singleListDestination != null) {
                null to backupManager.importLists(uri, singleListDestination)
            } else {
                backupManager.importAll(uri)
            }

            if (settings == null && listsResult == null) {
                return@withContext WearBackupActionResult(
                    success = false,
                    fileName = file.name,
                    errorDetail = "Unsupported or corrupted backup",
                )
            }

            if (settings != null) {
                settingsManager.restoreSettings(settings)
            }

            if (listsResult != null && listsResult.defaultListSongs.isNotEmpty()) {
                val existingDefault = songListManager.getSongs(ListIds.DEFAULT)
                val existingIds = existingDefault.mapTo(mutableSetOf()) { it.id }
                val toAdd = listsResult.defaultListSongs.filter { existingIds.add(it.id) }
                if (toAdd.isNotEmpty()) {
                    songListManager.setSongs(ListIds.DEFAULT, existingDefault + toAdd)
                }
            }

            refreshNow()
            WearBackupActionResult(
                success = true,
                fileName = file.name,
                importedListsCount = listsResult?.totalLists ?: 0,
                importedSettings = settings != null,
            )
        }.getOrElse { error ->
            WearBackupActionResult(success = false, fileName = file.name, errorDetail = error.message)
        }
    }
}
