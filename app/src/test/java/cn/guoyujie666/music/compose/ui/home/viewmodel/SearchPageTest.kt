package cn.guoyujie666.music.compose.ui.home.viewmodel

import cn.guoyujie666.music.compose.core.music.SongListItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchPageTest {
    @Test fun historyRoundTripsEscapedCharactersAndUnicode() {
        val words = listOf("歌曲\n第二行", "quoted \"word\"", "path\\name", "🎵")
        assertEquals(words, decodeSearchHistory(encodeSearchHistory(words)))
        assertEquals(emptyList<String>(), decodeSearchHistory(""))
    }

    @Test fun paginationKeepsSourceIdentityAndStopsOnRepeatedPage() {
        val first = SongListItem("1", "first", source = "kw")
        val second = first.copy(source = "wy")
        val page = mergePlaylistPage(listOf(first), listOf(first, second, second))
        assertEquals(listOf(first, second), page.playlists)
        assertTrue(page.hasMore)
        assertFalse(mergePlaylistPage(page.playlists, listOf(second, first)).hasMore)
        assertFalse(mergePlaylistPage(page.playlists, emptyList()).hasMore)
    }

    @Test fun staleResultDoesNotReplaceNewSearchOrItsDraft() {
        val current = SearchUiState(requestId = 2, submittedQuery = "new", query = "still typing", isSearching = true)
        val page = SearchPage(total = 10, hasMore = true)
        assertSame(current, current.applySearchPage(1, 2, page))
        val applied = current.applySearchPage(2, 1, page)
        assertEquals("still typing", applied.query)
        assertEquals("new", applied.submittedQuery)
        assertFalse(applied.isSearching)
        assertEquals(10, applied.total)
    }
}
