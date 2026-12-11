package cn.guoyujie666.music.compose.wear.filepicker

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WearFileRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test fun listsDirectoriesFirstIgnoresHiddenAndAppliesExtensionFilters() {
        val root = tempFolder.newFolder("watch_files")
        File(root, "SubFolder").mkdir()
        File(root, ".hidden_dir").mkdir()
        File(root, ".secret.js").writeText("ignored")
        File(root, "source.js").writeText("console.log('ok')")
        File(root, "backup.lxmc").writeText("{}")
        File(root, "track.mp3").writeText("audio")
        File(root, "readme.txt").writeText("notes")

        val allEntries = listFilesInDirectory(root, WearFileFilter.All, WearFilePickerMode.SelectFile)
        assertEquals(listOf("SubFolder", "backup.lxmc", "readme.txt", "source.js", "track.mp3"), allEntries.map { it.name })
        assertEquals(true, allEntries.first().isDirectory)

        val scripts = listFilesInDirectory(root, WearFileFilter.Scripts, WearFilePickerMode.SelectFile)
        assertEquals(listOf("SubFolder", "source.js"), scripts.map { it.name })

        val backups = listFilesInDirectory(root, WearFileFilter.Backups, WearFilePickerMode.SelectFile)
        assertEquals(listOf("SubFolder", "backup.lxmc"), backups.map { it.name })

        val dirsOnly = listFilesInDirectory(root, WearFileFilter.All, WearFilePickerMode.SelectDirectory)
        assertEquals(listOf("SubFolder"), dirsOnly.map { it.name })
    }

    @Test fun formatsFileSizesHumanReadably() {
        assertEquals("512 B", formatFileSize(512L))
        assertEquals("2.5 KB", formatFileSize(2560L))
        assertEquals("1.5 MB", formatFileSize(1572864L))
    }
}
