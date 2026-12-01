package cn.guoyujie666.music.compose.ui.home.tabs

import cn.guoyujie666.music.compose.core.model.MusicInfo
import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryDuplicatesTest {
    @Test fun removeAllDuplicatesKeepsTheFirstTrackInEachGroup() {
        val songs = listOf(
            track("first-a", "Track A"),
            track("first-b", "Track B"),
            track("second-a", "Track A (Live)"),
            track("second-b", "Track-B"),
            track("unique", "Other Track"),
        )
        val groups = duplicateSongGroups(songs)

        assertEquals(listOf(listOf(0, 2), listOf(1, 3)), groups.values.map { group -> group.map { it.index } })
        assertEquals(setOf("second-a", "second-b"), redundantSongIds(groups.values))
    }

    @Test fun duplicateIdsAreNeverRemovedIfOneOccurrenceMustBeKept() {
        val groups = duplicateSongGroups(listOf(track("same-id", "Track"), track("same-id", "Track")))

        assertEquals(emptySet<String>(), redundantSongIds(groups.values))
    }

    private fun track(id: String, name: String): MusicInfo = MusicInfo.local(id = id, name = name, singer = "")
}
