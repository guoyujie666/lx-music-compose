package cn.guoyujie666.music.compose.core.music

import cn.guoyujie666.music.compose.core.model.KnownSources
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.MusicInfoMetaOnline
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CommentPagerTest {
    private val source = mockk<MusicSource>(relaxed = true)
    private val a = song("a", KnownSources.KW)
    private val b = song("b", KnownSources.WY)

    private fun song(id: String, sourceId: String) = MusicInfo(
        id = id, name = id.uppercase(), singer = "singer", source = sourceId,
        meta = MusicInfoMetaOnline(songId = "song_$id", albumName = "")
    )

    private fun item(id: String) = CommentItem(id = id, userName = "u$id", content = "c$id")

    private fun TestScope.pager(): CommentPager = CommentPager(
        scope = this,
        sourceFor = { source },
        pageSize = 2,
        ioDispatcher = StandardTestDispatcher(testScheduler)
    )

    private fun comments(ids: List<String>, total: Int, page: Int, hasMore: Boolean) =
        CommentResult(list = ids.map(::item), total = total, page = page, hasMore = hasMore)

    @Test
    fun emptyCommentsAreMarkedLoadedInsteadOfStuckOnError() = runTest {
        every { source.supportsComments } returns true
        coEvery { source.getHotComments(any(), any(), any()) } returns Result.success(CommentResult())
        coEvery { source.getNewComments(any(), any(), any()) } returns Result.success(CommentResult())
        val pager = pager()
        pager.select(a)
        pager.refresh()
        advanceUntilIdle()
        val state = pager.state.value
        assertTrue(state.hot.loaded)
        assertTrue(state.newest.loaded)
        assertNull(state.hot.error)
        assertFalse(state.hot.hasMore)
        assertEquals(0, state.hot.items.size)
    }

    @Test
    fun loadMoreAppendsTheNextPageAndStopsAtTheEnd() = runTest {
        every { source.supportsComments } returns true
        coEvery { source.getNewComments(any(), 1, 2) } returns Result.success(
            comments(listOf("1", "2"), total = 3, page = 1, hasMore = true)
        )
        coEvery { source.getNewComments(any(), 2, 2) } returns Result.success(
            comments(listOf("3"), total = 3, page = 2, hasMore = true)
        )
        val pager = pager()
        pager.select(a)
        pager.refresh(CommentSort.NEW)
        advanceUntilIdle()
        assertEquals(listOf("1", "2"), pager.state.value.newest.items.map { it.id })

        pager.loadMore(CommentSort.NEW)
        advanceUntilIdle()
        assertEquals(listOf("1", "2", "3"), pager.state.value.newest.items.map { it.id })
        // A short final page means the server has nothing left even if it claims more.
        assertFalse(pager.state.value.newest.hasMore)

        pager.loadMore(CommentSort.NEW)
        advanceUntilIdle()
        coVerify(exactly = 2) { source.getNewComments(any(), any(), any()) }
    }

    @Test
    fun failedPageKeepsExistingItemsAndRetryUsesTheSamePage() = runTest {
        every { source.supportsComments } returns true
        coEvery { source.getNewComments(any(), 1, 2) } returns Result.success(
            comments(listOf("1", "2"), total = 6, page = 1, hasMore = true)
        )
        coEvery { source.getNewComments(any(), 2, 2) } returns Result.failure(java.io.IOException("网络中断"))
        val pager = pager()
        pager.select(a)
        pager.refresh(CommentSort.NEW)
        advanceUntilIdle()
        pager.loadMore(CommentSort.NEW)
        advanceUntilIdle()
        assertEquals(listOf("1", "2"), pager.state.value.newest.items.map { it.id })
        assertEquals("网络中断", pager.state.value.newest.error)
        // Auto load-more must not spin while the tab is showing an error.
        pager.loadMore(CommentSort.NEW)
        advanceUntilIdle()
        coVerify(exactly = 1) { source.getNewComments(any(), 2, 2) }

        coEvery { source.getNewComments(any(), 2, 2) } returns Result.success(
            comments(listOf("3", "4"), total = 6, page = 2, hasMore = true)
        )
        pager.retry(CommentSort.NEW)
        advanceUntilIdle()
        assertEquals(listOf("1", "2", "3", "4"), pager.state.value.newest.items.map { it.id })
        assertNull(pager.state.value.newest.error)
    }

    @Test
    fun switchingSongsDropsLateResponsesFromThePreviousSong() = runTest {
        every { source.supportsComments } returns true
        val gate = CompletableDeferred<Result<CommentResult>>()
        coEvery { source.getHotComments(match { it.id == "a" }, any(), any()) } coAnswers { gate.await() }
        coEvery { source.getHotComments(match { it.id == "b" }, any(), any()) } returns Result.success(
            comments(listOf("b1"), total = 1, page = 1, hasMore = false)
        )
        coEvery { source.getNewComments(any(), any(), any()) } returns Result.success(CommentResult())
        val pager = pager()
        pager.select(a)
        pager.refresh(CommentSort.HOT)
        advanceUntilIdle()

        pager.select(b)
        pager.refresh(CommentSort.HOT)
        advanceUntilIdle()
        gate.complete(Result.success(comments(listOf("a1"), total = 1, page = 1, hasMore = false)))
        advanceUntilIdle()

        assertEquals("b", pager.state.value.musicInfo?.id)
        assertEquals(listOf("b1"), pager.state.value.hot.items.map { it.id })
    }

    @Test
    fun refreshKeepsOneRequestPerTabAndReplacesOldItems() = runTest {
        every { source.supportsComments } returns true
        val first = CompletableDeferred<Result<CommentResult>>()
        var calls = 0
        coEvery { source.getHotComments(any(), any(), any()) } coAnswers {
            calls++
            if (calls == 1) first.await()
            else Result.success(comments(listOf("fresh"), total = 1, page = 1, hasMore = false))
        }
        coEvery { source.getNewComments(any(), any(), any()) } returns Result.success(CommentResult())
        val pager = pager()
        pager.select(a)
        pager.refresh(CommentSort.HOT)
        advanceUntilIdle()
        pager.refresh(CommentSort.HOT)
        advanceUntilIdle()
        first.complete(Result.success(comments(listOf("stale"), total = 1, page = 1, hasMore = false)))
        advanceUntilIdle()
        assertEquals(listOf("fresh"), pager.state.value.hot.items.map { it.id })
    }

    @Test
    fun unsupportedSourceReportsAnErrorInsteadOfAnEmptyList() = runTest {
        every { source.supportsComments } returns false
        val pager = pager()
        pager.select(a)
        pager.refresh(CommentSort.HOT)
        advanceUntilIdle()
        assertEquals("该音源暂不支持评论", pager.state.value.hot.error)
        assertFalse(pager.state.value.hot.loaded)
    }

    @Test
    fun selectingTheSameSongAgainKeepsLoadedPages() = runTest {
        every { source.supportsComments } returns true
        coEvery { source.getHotComments(any(), any(), any()) } returns Result.success(
            comments(listOf("1", "2"), total = 4, page = 1, hasMore = true)
        )
        coEvery { source.getNewComments(any(), any(), any()) } returns Result.success(CommentResult())
        val pager = pager()
        pager.select(a)
        pager.refresh(CommentSort.HOT)
        advanceUntilIdle()
        pager.select(a.copy(name = "renamed"))
        assertEquals(listOf("1", "2"), pager.state.value.hot.items.map { it.id })
    }

    @Test
    fun duplicateItemsAcrossPagesAreCollapsed() = runTest {
        every { source.supportsComments } returns true
        coEvery { source.getHotComments(any(), 1, 2) } returns Result.success(
            comments(listOf("1", "2"), total = 4, page = 1, hasMore = true)
        )
        coEvery { source.getHotComments(any(), 2, 2) } returns Result.success(
            comments(listOf("2", "3"), total = 4, page = 2, hasMore = true)
        )
        coEvery { source.getNewComments(any(), any(), any()) } returns Result.success(CommentResult())
        val pager = pager()
        pager.select(a)
        pager.refresh(CommentSort.HOT)
        advanceUntilIdle()
        pager.loadMore(CommentSort.HOT)
        advanceUntilIdle()
        assertEquals(listOf("1", "2", "3"), pager.state.value.hot.items.map { it.id })
    }

    @Test
    fun clearingTheSongCancelsPendingWork() = runTest {
        every { source.supportsComments } returns true
        val gate = CompletableDeferred<Result<CommentResult>>()
        coEvery { source.getHotComments(any(), any(), any()) } coAnswers { gate.await() }
        coEvery { source.getNewComments(any(), any(), any()) } coAnswers { gate.await() }
        val pager = pager()
        pager.select(a)
        pager.refresh()
        advanceUntilIdle()
        pager.select(null)
        assertNull(pager.state.value.musicInfo)
        gate.complete(Result.success(comments(listOf("late"), total = 1, page = 1, hasMore = false)))
        advanceUntilIdle()
        assertTrue(pager.state.value.hot.items.isEmpty())
        assertFalse(pager.state.value.hot.isLoading)
    }
}
