package cn.guoyujie666.music.compose.ui.home.viewmodel

import cn.guoyujie666.music.compose.core.model.MusicInfo
import org.junit.Assert.*
import org.junit.Test

class OnlineListPlaybackTest {
    private val a = MusicInfo("a", "Alpha", "Artist", "kw")
    private val b = MusicInfo("b", "Beta", "Artist", "kw")
    private val c = MusicInfo("c", "Gamma", "Artist", "kw")
    private val songs = listOf(a, b, c)

    private class Recorder {
        val lists = mutableListOf<Triple<String, List<MusicInfo>, Int>>()
        val singles = mutableListOf<MusicInfo>()
        fun play(id: String, songs: List<MusicInfo>, index: Int, enabled: Boolean) =
            playOnlineListSelection(id, songs, index, enabled, { key, list, i ->
                lists.add(Triple(key, list, i))
            }, { singles.add(it) })
    }

    @Test fun enabledLeaderboardUsesClickedIndexAndWholeLoadedList() {
        val r = Recorder()
        r.play("leaderboard:kw:01", songs, 1, true)
        assertEquals(listOf(Triple("leaderboard:kw:01", songs, 1)), r.lists)
        assertTrue(r.singles.isEmpty())
    }

    @Test fun enabledPlaylistUsesExactOccurrenceEvenWithDuplicates() {
        val r = Recorder()
        val duplicateSongs = listOf(a, b, a, c)
        r.play("songlist:kw:01", duplicateSongs, 2, true)
        assertEquals(listOf(Triple("songlist:kw:01", duplicateSongs, 2)), r.lists)
        assertTrue(r.singles.isEmpty())
    }

    @Test fun disabledBothCollectionsUseTrialPlaybackOnly() {
        val r = Recorder()
        r.play("leaderboard:kw:01", songs, 1, false)
        r.play("songlist:kw:01", songs, 2, false)
        assertEquals(listOf(b, c), r.singles)
        assertTrue(r.lists.isEmpty())
    }

    @Test fun settingChangesApplyToTheNextSelection() {
        val r = Recorder()
        r.play("leaderboard:kw:01", songs, 0, false)
        r.play("leaderboard:kw:01", songs, 2, true)
        r.play("songlist:kw:02", songs, 1, false)
        assertEquals(listOf(a, b), r.singles)
        assertEquals(listOf(Triple("leaderboard:kw:01", songs, 2)), r.lists)
    }

    @Test fun invalidIndexOrEmptyListNeverStartsPlayback() {
        val r = Recorder()
        for (enabled in listOf(true, false)) {
            r.play("songlist:kw:01", songs, -1, enabled)
            r.play("leaderboard:kw:01", songs, songs.size, enabled)
            r.play("leaderboard:kw:01", emptyList(), 0, enabled)
        }
        assertTrue(r.singles.isEmpty())
        assertTrue(r.lists.isEmpty())
    }
}
