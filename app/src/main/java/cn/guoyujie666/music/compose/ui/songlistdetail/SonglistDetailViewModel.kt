package cn.guoyujie666.music.compose.ui.songlistdetail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.music.AggregateSearch
import cn.guoyujie666.music.compose.core.music.SongListDetailResult
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

private const val PAGE_SIZE = 100

/** Parse common playlist links while preserving provider-specific IDs. */
internal fun parseSongListId(input: String): String {
    val s = input.trim()
    if (s.all { it.isDigit() }) return s
    // Extract id=xxx or playlistId=xxx from URL params (wy, tx, mg).
    Regex("""[?&]id=(\d+)""").find(s)?.groupValues?.get(1)?.let { return it }
    Regex("""playlistId=(\d+)""").find(s)?.groupValues?.get(1)?.let { return it }
    Regex("""/playlist_detail/(\d+)""").find(s)?.groupValues?.get(1)?.let { return it }
    Regex("""/playlist/(\d+)""").find(s)?.groupValues?.get(1)?.let { return it }
    Regex("""/playsquare/(\d+)(?:\.html)?""").find(s)?.groupValues?.get(1)?.let { return it }
    // KG needs the full gcid_xxx for decodeGcid.
    Regex("""(gcid_\w+)""").find(s)?.groupValues?.get(1)?.let { return it }
    Regex("""/special/single/(\d+)""").find(s)?.groupValues?.get(1)?.let { return it }
    return s
}

data class SongListDetailUiState(
    val listId: String = "",
    val source: String = "",
    val songs: List<MusicInfo> = emptyList(),
    val total: Int = 0,
    val page: Int = 1,
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val error: String? = null,
    val name: String = "",
    val pic: String? = null,
    val desc: String = "",
    val author: String = "",
    val playCount: Long = 0,
    val canLoadMore: Boolean = false,
)

@HiltViewModel
class SonglistDetailViewModel @Inject constructor(
    private val search: AggregateSearch,
) : ViewModel() {
    private val _state = MutableStateFlow(SongListDetailUiState())
    val state: StateFlow<SongListDetailUiState> = _state.asStateFlow()

    private enum class Request { INITIAL, REFRESH, APPEND }

    private var requestJob: Job? = null
    private var failedRequest: Request? = null

    fun load(rawId: String, source: String) {
        val listId = parseSongListId(rawId)
        val current = _state.value
        val samePlaylist = current.listId == listId && current.source == source
        val hasActiveOrCachedRequest = requestJob?.isCancelled == false &&
            (current.error == null || current.songs.isNotEmpty())
        if (samePlaylist && hasActiveOrCachedRequest) return

        request(SongListDetailUiState(listId = listId, source = source), Request.INITIAL)
    }

    fun refresh() {
        val current = _state.value
        if (requestJob == null || current.isRefreshing) return
        request(current, Request.REFRESH)
    }

    fun loadMore() {
        val current = _state.value
        if (!current.canLoadMore || current.isLoading || current.isRefreshing || current.error != null) return
        request(current, Request.APPEND)
    }

    fun retry() {
        val kind = failedRequest ?: return
        request(_state.value, kind)
    }

    private fun request(snapshot: SongListDetailUiState, kind: Request) {
        requestJob?.cancel()
        failedRequest = null
        val page = if (kind == Request.APPEND) snapshot.page + 1 else 1
        val loading = snapshot.copy(
            isLoading = kind != Request.REFRESH,
            isRefreshing = kind == Request.REFRESH,
            error = null,
        )
        _state.value = loading
        requestJob = viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    require(snapshot.listId.isNotBlank()) { "Missing playlist ID" }
                    val provider = requireNotNull(search.getSource(snapshot.source)) {
                        "Unsupported playlist source: ${snapshot.source}"
                    }
                    provider.getSongListDetail(snapshot.listId, page, PAGE_SIZE).getOrThrow()
                }
                ensureActive()
                _state.value = loading.withPage(page, result)
            } catch (e: CancellationException) {
                // The provider can cancel independently while this request still owns the state.
                if (isActive) _state.value = loading.finished()
                throw e
            } catch (e: Exception) {
                ensureActive()
                failedRequest = kind
                _state.value = loading.finished(error = e.message?.takeIf { it.isNotBlank() } ?: "Failed to load playlist")
            }
        }
    }

    private fun SongListDetailUiState.withPage(page: Int, result: SongListDetailResult): SongListDetailUiState {
        val incoming = result.list
        fun matchesPageAt(offset: Int): Boolean = incoming.indices.all { index ->
            val existing = songs[offset + index]
            val returned = incoming[index]
            existing.source == returned.source && existing.id == returned.id && existing.meta.songId == returned.meta.songId
        }
        val repeated = page > 1 && incoming.isNotEmpty() && incoming.size <= songs.size &&
            (matchesPageAt(0) || matchesPageAt(songs.size - incoming.size))
        if (repeated) return finished().copy(canLoadMore = false)

        val merged = if (page == 1) incoming else songs + incoming
        val reportedTotal = result.total.takeIf { it > 0 } ?: total.takeIf { page > 1 && it > songs.size }
        val hasMore = result.list.isNotEmpty() && (reportedTotal?.let { merged.size < it }
            ?: (result.list.size >= PAGE_SIZE))
        val info = result.info
        return finished().copy(
            songs = merged,
            total = maxOf(merged.size, reportedTotal ?: 0),
            page = page,
            canLoadMore = hasMore,
            name = info.name.ifEmpty { name },
            pic = info.pic?.takeIf { it.isNotBlank() } ?: pic,
            desc = info.desc.ifEmpty { desc },
            author = info.author.ifEmpty { author },
            playCount = info.playCount.takeIf { it > 0 } ?: playCount,
        )
    }

    private fun SongListDetailUiState.finished(error: String? = null) =
        copy(isLoading = false, isRefreshing = false, error = error)
}
