package cn.guoyujie666.music.compose.core.music

import cn.guoyujie666.music.compose.core.model.MusicInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class CommentSort { HOT, NEW }

data class CommentPageState(
    val items: List<CommentItem> = emptyList(),
    val total: Int = 0,
    val page: Int = 0,
    val hasMore: Boolean = false,
    val isLoading: Boolean = false,
    val error: String? = null,
    val loaded: Boolean = false
)

data class SongCommentsState(
    val musicInfo: MusicInfo? = null,
    val hot: CommentPageState = CommentPageState(),
    val newest: CommentPageState = CommentPageState()
) {
    fun page(sort: CommentSort): CommentPageState = if (sort == CommentSort.HOT) hot else newest
}

/** Main-thread state holder; each tab has independent requests, errors and pagination. */
class CommentPager(
    private val scope: CoroutineScope,
    private val sourceFor: (MusicInfo) -> MusicSource?,
    private val pageSize: Int = 20,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    private val _state = MutableStateFlow(SongCommentsState())
    val state = _state.asStateFlow()
    private var generation = 0L
    private val versions = mutableMapOf<CommentSort, Long>()
    private val jobs = mutableMapOf<CommentSort, Job>()

    fun select(musicInfo: MusicInfo?) {
        val previous = _state.value.musicInfo
        if (previous?.let { Triple(it.source, it.id, it.meta.songId) } ==
            musicInfo?.let { Triple(it.source, it.id, it.meta.songId) }) return
        generation++
        jobs.values.forEach { it.cancel() }
        jobs.clear()
        _state.value = SongCommentsState(musicInfo = musicInfo)
    }

    fun refresh(sort: CommentSort? = null) {
        if (sort == null) CommentSort.entries.forEach { load(it, true) } else load(sort, true)
    }

    fun loadMore(sort: CommentSort) {
        val page = _state.value.page(sort)
        if (page.isLoading || page.error != null || (page.loaded && !page.hasMore)) return
        load(sort, refresh = !page.loaded)
    }

    fun retry(sort: CommentSort) {
        val page = _state.value.page(sort)
        if (!page.isLoading) load(sort, refresh = !page.loaded)
    }

    private fun update(sort: CommentSort, transform: (CommentPageState) -> CommentPageState) {
        _state.update { old ->
            if (sort == CommentSort.HOT) old.copy(hot = transform(old.hot))
            else old.copy(newest = transform(old.newest))
        }
    }

    private fun load(sort: CommentSort, refresh: Boolean) {
        val music = _state.value.musicInfo ?: return
        val generation = generation
        val version = (versions[sort] ?: 0L) + 1L
        versions[sort] = version
        jobs.remove(sort)?.cancel()
        val previous = _state.value.page(sort)
        val nextPage = if (refresh) 1 else previous.page + 1
        update(sort) { if (refresh) CommentPageState(isLoading = true) else it.copy(isLoading = true, error = null) }
        jobs[sort] = scope.launch {
            try {
                val result = withContext(ioDispatcher) {
                    val source = sourceFor(music)?.takeIf { it.supportsComments }
                        ?: error("该音源暂不支持评论")
                    when (sort) {
                        CommentSort.HOT -> source.getHotComments(music, nextPage, pageSize)
                        CommentSort.NEW -> source.getNewComments(music, nextPage, pageSize)
                    }.getOrThrow()
                }
                currentCoroutineContext().ensureActive()
                if (this@CommentPager.generation != generation || versions[sort] != version) return@launch
                update(sort) {
                    val before = if (refresh) emptyList() else it.items
                    val combined = (before + result.list).distinctBy { item ->
                        item.id.ifBlank { "${item.userId}:${item.userName}:${item.timestamp}:${item.content}" }
                    }
                    it.copy(
                        items = combined,
                        total = result.total.coerceAtLeast(combined.size),
                        page = nextPage,
                        // A short page means the server is done; this also stops a source that
                        // always reports hasMore from being requested forever.
                        hasMore = result.hasMore && result.list.size >= pageSize &&
                            (refresh || combined.size > before.size),
                        isLoading = false,
                        error = null,
                        loaded = true
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (this@CommentPager.generation == generation && versions[sort] == version) {
                    update(sort) { it.copy(isLoading = false, error = e.message?.take(160) ?: "评论加载失败") }
                }
            }
        }
    }
}
