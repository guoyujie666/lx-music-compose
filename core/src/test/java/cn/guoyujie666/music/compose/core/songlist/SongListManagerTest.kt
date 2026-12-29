package cn.guoyujie666.music.compose.core.songlist

import android.content.Context
import android.content.ContentResolver
import android.content.SharedPreferences
import android.net.Uri
import cn.guoyujie666.music.compose.core.backup.BackupManager
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.MusicInfoMetaOnline
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream

class SongListManagerTest {
    @Test
    fun createListGeneratesUniqueIdsForRapidImports() {
        val manager = SongListManager(context())

        val first = manager.createList("First")
        val second = manager.createList("Second")

        assertNotEquals(first.id, second.id)
        assertEquals(listOf(first, second), manager.lists.value)
    }

    @Test
    fun importListKeepsBackupIdAndMergesSongs() {
        val manager = SongListManager(context())
        val first = song("one")
        val second = song("two")

        manager.importList("backup-list", "Imported", listOf(first))
        manager.importList("backup-list", "Imported", listOf(first, second, second))

        assertEquals(listOf(UserSongList("backup-list", "Imported")), manager.lists.value)
        assertEquals(listOf(first, second), manager.getSongs("backup-list"))
    }

    @Test
    fun fullBackupRestoresSeparateListsFromTheLibraryAndOnRepeat() {
        val context = context()
        val lists = SongListManager(context)
        val backup = BackupManager(context, lists)
        val backupFile = backupUri(context, """
            {"type":"playList_v2","data":[
              {"id":"default","name":"list__name_default","list":[${backupSong("trial")}]},
              {"id":"love","name":"list__name_love","list":[]},
              {"id":"kg_list","name":"First","list":[${backupSong("first")}]},
              {"id":"userlist_1","name":"Second","list":[${backupSong("second")}]}
            ]}
        """.trimIndent())

        repeat(2) {
            val result = backup.importLists(backupFile, singleListDestination = "love")
            assertNotNull(result)
            assertEquals(listOf("trial"), result!!.defaultListSongs.map { it.id })
            assertEquals(listOf("kg_list", "userlist_1"), lists.lists.value.map { it.id })
            assertEquals(listOf("first"), lists.getSongs("kg_list").map { it.id })
            assertEquals(listOf("second"), lists.getSongs("userlist_1").map { it.id })
            assertEquals(emptyList<MusicInfo>(), lists.getSongs("love"))
        }
    }

    @Test
    fun singleListBackupUsesTheSelectedListInTheLibrary() {
        val context = context()
        val lists = SongListManager(context)
        val backupFile = backupUri(context, """
            {"type":"playListPart_v2","data":
              {"id":"source_list","name":"Source","list":[${backupSong("track")}]}}
        """.trimIndent())

        val result = BackupManager(context, lists).importLists(backupFile, singleListDestination = "default")

        assertEquals(listOf("track"), result?.defaultListSongs?.map { it.id })
        assertEquals(emptyList<UserSongList>(), lists.lists.value)
    }

    @Test
    fun loadingMetadataWithDuplicateIdsKeepsOneSelectableListPerId() {
        val manager = SongListManager(context(mutableMapOf("list_meta" to """
            [{"id":"user_1","name":"First"},{"id":"user_1","name":"Second"},{"id":"user_2","name":"Third"}]
        """.trimIndent())))

        assertEquals(listOf("user_1", "user_2"), manager.lists.value.map { it.id })
    }

    @Test
    fun songsCacheStaysConsistentAcrossMutationsAndAvoidsRepeatedDeserialization() {
        val values = mutableMapOf<String, String>()
        var readCount = 0
        val context = mockk<Context>()
        val preferences = mockk<SharedPreferences>()
        val editor = mockk<SharedPreferences.Editor>()
        every { context.getSharedPreferences("lx_songlists", Context.MODE_PRIVATE) } returns preferences
        every { preferences.getString(any(), any()) } answers {
            if (firstArg<String>().startsWith("songs_")) readCount++
            values[firstArg()] ?: secondArg()
        }
        every { preferences.edit() } returns editor
        every { editor.putString(any(), any()) } answers {
            values[firstArg()] = secondArg()
            editor
        }
        every { editor.remove(any()) } answers {
            values.remove(firstArg())
            editor
        }
        every { editor.apply() } returns Unit

        val manager = SongListManager(context)
        val s1 = song("s1")
        val s2 = song("s2")

        assertTrue(manager.addSong("love", s1))
        assertFalse(manager.addSong("love", s1))
        assertTrue(manager.addSong("love", s2))

        val readsAfterPopulate = readCount
        repeat(10) {
            assertTrue(manager.containsSong("love", "s1"))
            assertFalse(manager.containsSong("love", "missing"))
            assertEquals(listOf(s1, s2), manager.getSongs("love"))
        }
        assertEquals(readsAfterPopulate, readCount)

        assertTrue(manager.moveSong("love", "target", s1))
        assertFalse(manager.containsSong("love", "s1"))
        assertTrue(manager.containsSong("target", "s1"))

        manager.removeSong("love", "s2")
        assertEquals(emptyList<MusicInfo>(), manager.getSongs("love"))
    }

    @Test
    fun atomicSnapshotKeepsSongsAndContainsConsistentUnderConcurrentMutations() {
        val manager = SongListManager(context())
        val songs = (0 until 40).map { song("track_$it") }
        manager.setSongs("love", songs.take(20))

        val errors = java.util.concurrent.CopyOnWriteArrayList<Throwable>()
        val writer = Thread {
            runCatching {
                repeat(100) { round ->
                    val s = songs[round % songs.size]
                    if (round % 2 == 0) manager.addSong("love", s) else manager.removeSong("love", s.id)
                }
            }.onFailure(errors::add)
        }
        val reader = Thread {
            runCatching {
                repeat(200) {
                    val list = manager.getSongs("love")
                    val ids = list.map { it.id }.toSet()
                    assertEquals(list.size, ids.size)
                    // After each read, containsSong must succeed without throwing or corrupting state.
                    if (list.isNotEmpty()) {
                        manager.containsSong("love", list.first().id)
                    }
                }
            }.onFailure(errors::add)
        }
        writer.start()
        reader.start()
        writer.join()
        reader.join()
        assertTrue("Unexpected concurrency errors: $errors", errors.isEmpty())
    }

    private fun context(values: MutableMap<String, String> = mutableMapOf()): Context {
        val context = mockk<Context>()
        val preferences = mockk<SharedPreferences>()
        val editor = mockk<SharedPreferences.Editor>()
        every { context.getSharedPreferences("lx_songlists", Context.MODE_PRIVATE) } returns preferences
        every { preferences.getString(any(), any()) } answers { values[firstArg()] ?: secondArg() }
        every { preferences.edit() } returns editor
        every { editor.putString(any(), any()) } answers {
            values[firstArg()] = secondArg()
            editor
        }
        every { editor.remove(any()) } answers {
            values.remove(firstArg())
            editor
        }
        every { editor.apply() } returns Unit
        return context
    }

    private fun backupUri(context: Context, json: String): Uri {
        val uri = mockk<Uri>()
        val resolver = mockk<ContentResolver>()
        val bytes = ByteArrayOutputStream().also { buffer ->
            GZIPOutputStream(buffer).use { it.write(json.toByteArray()) }
        }.toByteArray()
        every { context.contentResolver } returns resolver
        every { resolver.openInputStream(uri) } answers { bytes.inputStream() }
        return uri
    }

    private fun backupSong(id: String) = """{"id":"$id","name":"Song","singer":"Artist","source":"kw","meta":{"songId":"$id"}}"""

    private fun song(id: String) = MusicInfo(
        id = id,
        name = id,
        singer = "Artist",
        source = "kw",
        meta = MusicInfoMetaOnline(songId = id, albumName = "Album"),
    )
}
