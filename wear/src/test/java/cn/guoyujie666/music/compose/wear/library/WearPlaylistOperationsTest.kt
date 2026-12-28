package cn.guoyujie666.music.compose.wear.library

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import cn.guoyujie666.music.compose.core.backup.BackupManager
import cn.guoyujie666.music.compose.core.model.KnownSources
import cn.guoyujie666.music.compose.core.model.ListIds
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.MusicInfoMetaLocal
import cn.guoyujie666.music.compose.core.model.MusicInfoMetaOnline
import cn.guoyujie666.music.compose.core.setting.SettingsManager
import cn.guoyujie666.music.compose.core.songlist.SongListManager
import java.io.File
import kotlin.random.Random
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class WearPlaylistOperationsTest {

    private fun onlineSong(
        id: String,
        name: String,
        singer: String,
        album: String = "",
        interval: String? = "03:00",
        source: String = KnownSources.WY,
    ) = MusicInfo(
        id = id,
        name = name,
        singer = singer,
        source = source,
        interval = interval,
        meta = MusicInfoMetaOnline(songId = id, albumName = album),
    )

    private fun localSong(id: String, name: String, singer: String, album: String = "Local Album") = MusicInfo(
        id = id,
        name = name,
        singer = singer,
        source = KnownSources.LOCAL,
        interval = "04:12",
        meta = MusicInfoMetaLocal(songId = id, albumName = album, filePath = "content://media/external/audio/media/$id"),
    )

    @Test
    fun parsesIntervalStringsToSeconds() {
        assertEquals(0L, parseIntervalSeconds(null))
        assertEquals(0L, parseIntervalSeconds(""))
        assertEquals(225L, parseIntervalSeconds("03:45"))
        assertEquals(3730L, parseIntervalSeconds("1:02:10"))
        assertEquals(42L, parseIntervalSeconds("42"))
    }

    @Test
    fun sortsByAllFieldsAndOrders() {
        val songs = listOf(
            onlineSong("1", "Zephyr", "B Artist", album = "Beta", interval = "04:00", source = KnownSources.WY),
            onlineSong("2", "Alpha", "C Artist", album = "Gamma", interval = "02:30", source = KnownSources.KG),
            onlineSong("3", "Midnight", "A Artist", album = "Alpha", interval = "05:10", source = KnownSources.TX),
        )

        assertEquals(
            listOf("2", "3", "1"),
            sortPlaylistSongs(songs, WearSortField.Title, WearSortOrder.Ascending).map { it.id },
        )
        assertEquals(
            listOf("1", "3", "2"),
            sortPlaylistSongs(songs, WearSortField.Title, WearSortOrder.Descending).map { it.id },
        )
        assertEquals(
            listOf("3", "1", "2"),
            sortPlaylistSongs(songs, WearSortField.Artist, WearSortOrder.Ascending).map { it.id },
        )
        assertEquals(
            listOf("3", "1", "2"),
            sortPlaylistSongs(songs, WearSortField.Album, WearSortOrder.Ascending).map { it.id },
        )
        assertEquals(
            listOf("2", "1", "3"),
            sortPlaylistSongs(songs, WearSortField.Duration, WearSortOrder.Ascending).map { it.id },
        )
        assertEquals(
            listOf("2", "3", "1"),
            sortPlaylistSongs(songs, WearSortField.Source, WearSortOrder.Ascending).map { it.id },
        )
        val shuffled = sortPlaylistSongs(songs, WearSortField.Title, WearSortOrder.Shuffle, Random(42))
        assertEquals(songs.map { it.id }.toSet(), shuffled.map { it.id }.toSet())
    }

    @Test
    fun reordersByStepTopAndBottomWithClamping() {
        val songs = listOf(
            onlineSong("1", "A", "S"),
            onlineSong("2", "B", "S"),
            onlineSong("3", "C", "S"),
        )

        val (down, downIdx) = moveSongStep(songs, 0, 1)
        assertEquals(listOf("2", "1", "3"), down.map { it.id })
        assertEquals(1, downIdx)

        val (top, topIdx) = moveSongToTop(down, 2)
        assertEquals(listOf("3", "2", "1"), top.map { it.id })
        assertEquals(0, topIdx)

        val (bottom, bottomIdx) = moveSongToBottom(top, 0)
        assertEquals(listOf("2", "1", "3"), bottom.map { it.id })
        assertEquals(2, bottomIdx)

        val (clamped, clampedIdx) = moveSongStep(bottom, 2, 5)
        assertEquals(listOf("2", "1", "3"), clamped.map { it.id })
        assertEquals(2, clampedIdx)
    }

    @Test
    fun detectsAndRemovesDuplicateSongsPreservingFirst() {
        val songs = listOf(
            onlineSong("a1", "Blue Hour", "LX Sessions", source = KnownSources.WY),
            onlineSong("b1", "Night Drive", "LX Sessions", source = KnownSources.TX),
            onlineSong("a2", "  blue   hour ", "lx sessions", source = KnownSources.KG),
            onlineSong("a3", "Blue Hour", "LX Sessions", source = KnownSources.KW),
        )

        val groups = findDuplicateSongs(songs)
        assertEquals(1, groups.size)
        assertEquals(3, groups.first().entries.size)
        assertTrue(groups.first().entries[0].keepByDefault)
        assertFalse(groups.first().entries[1].keepByDefault)
        assertFalse(groups.first().entries[2].keepByDefault)

        val removable = groups.flatMap { g -> g.entries.filter { !it.keepByDefault }.map { it.indexInList } }.toSet()
        val cleaned = removeDuplicateIndices(songs, removable)
        assertEquals(listOf("a1", "b1"), cleaned.map { it.id })
    }

    @Test
    fun filtersPlaylistSongsByTitleArtistAndAlbum() {
        val songs = listOf(
            onlineSong("1", "Blue Hour", "Aurora", album = "Midnight"),
            onlineSong("2", "Night Drive", "Kavinsky", album = "OutRun"),
        )
        assertEquals(listOf("1"), filterPlaylistSongs(songs, "aurora").map { it.id })
        assertEquals(listOf("2"), filterPlaylistSongs(songs, "outrun").map { it.id })
        assertEquals(listOf("1", "2"), filterPlaylistSongs(songs, "   ").map { it.id })
    }

    @Test
    fun backgroundInitialSnapshotRestoresPersistedPlaylistsAndDoesNotOverwriteNewMutation(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val lists = SongListManager(context)
        val saved = onlineSong("saved", "Saved", "A")
        val newer = onlineSong("newer", "Newer", "B")
        lists.setSongs(ListIds.LOVE, listOf(saved))
        val custom = lists.createList("Before launch")
        lists.setSongs(custom.id, listOf(saved))
        val controller = WearLibraryController(context, lists, BackupManager(context, lists), SettingsManager(context))
        // This mutation can race the launch-time background snapshot.
        controller.addSongsToPlaylist(custom.id, listOf(newer))
        val loaded = withTimeout(5_000) { controller.uiState.first { !it.isLoading } }
        assertEquals(listOf(saved, newer), loaded.songsOf(custom.id))
        assertTrue(loaded.isLoved(saved.id))
        assertEquals(listOf(saved, newer), lists.getSongs(custom.id))
    }

    @Test fun trialPlayMovesOnlyTheSelectedSongToTheConfiguredEnd() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val lists = SongListManager(context)
        val controller = WearLibraryController(context, lists, BackupManager(context, lists), SettingsManager(context))
        val first = onlineSong("wy_1", "One", "A")
        val second = onlineSong("wy_2", "Two", "B")
        val local = localSong("local", "Three", "C")
        controller.recordTrialPlay(first, atTop = false)
        controller.recordTrialPlay(second, atTop = false)
        controller.recordTrialPlay(local, atTop = true)
        assertEquals(listOf(local, first, second), controller.uiState.value.songsOf(ListIds.DEFAULT))
        val updated = second.copy(name = "Updated title")
        controller.recordTrialPlay(updated, atTop = true)
        assertEquals(listOf(updated, local, first), lists.getSongs(ListIds.DEFAULT))
        controller.recordTrialPlay(updated, atTop = false)
        assertEquals(listOf(local, first, updated), lists.getSongs(ListIds.DEFAULT))
    }

    @Test
    fun exportsAndImportsLxmcBackupRoundTripThroughController(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val songListManager = SongListManager(context)
        val backupManager = BackupManager(context, songListManager)
        val settingsManager = SettingsManager(context)
        val controller = WearLibraryController(context, songListManager, backupManager, settingsManager)

        val s1 = localSong("local_1", "Blue Hour", "LX Sessions")
        val s2 = onlineSong("wy_2", "Night Drive", "LX Sessions", album = "OutRun")
        controller.addSongsToPlaylist(ListIds.DEFAULT, listOf(s1))
        controller.toggleLove(s2)
        val custom = controller.createPlaylist("Workout")!!
        controller.addSongsToPlaylist(custom.id, listOf(s1, s2))

        val backupDir = File(context.cacheDir, "wear_backup_test_${System.nanoTime()}").apply { mkdirs() }
        try {
            val exportResult = controller.exportBackup(WearBackupKind.AllLists, backupDir)
            assertTrue("Export should succeed: ${exportResult.errorDetail}", exportResult.success)
            val exportedFile = File(backupDir, exportResult.fileName!!)
            assertTrue(exportedFile.exists() && exportedFile.length() > 0L)

            // Wipe lists and restore from the exported .lxmc file
            controller.removeSongs(ListIds.DEFAULT, setOf(s1.id))
            controller.removeSongs(ListIds.LOVE, setOf(s2.id))
            controller.deletePlaylist(custom.id)
            assertTrue(controller.uiState.value.songsOf(ListIds.DEFAULT).isEmpty())
            assertTrue(controller.uiState.value.songsOf(ListIds.LOVE).isEmpty())

            val importResult = controller.importBackup(exportedFile)
            assertTrue("Import should succeed: ${importResult.errorDetail}", importResult.success)
            assertEquals(3, importResult.importedListsCount)
            assertEquals(listOf(s1.id), controller.uiState.value.songsOf(ListIds.DEFAULT).map { it.id })
            assertEquals(listOf(s2.id), controller.uiState.value.songsOf(ListIds.LOVE).map { it.id })
            assertEquals(listOf(s1.id, s2.id), controller.uiState.value.songsOf(custom.id).map { it.id })
        } finally {
            backupDir.deleteRecursively()
        }
    }
}
