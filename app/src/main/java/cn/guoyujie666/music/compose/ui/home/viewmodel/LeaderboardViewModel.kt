package cn.guoyujie666.music.compose.ui.home.viewmodel

import cn.guoyujie666.music.compose.core.model.KnownSources
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.music.AggregateSearch
import cn.guoyujie666.music.compose.core.music.LeaderboardItem
import cn.guoyujie666.music.compose.core.setting.SettingsManager
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal val leaderboardSources = KnownSources.allOnline

data class LeaderboardUiState(
    val selectedSource: String = leaderboardSources.first(),
    val boards: List<LeaderboardItem> = emptyList(),
    val selectedBoard: LeaderboardItem? = null,
    val songs: List<MusicInfo> = emptyList(),
    val total: Int = 0,
    val page: Int = 1,
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val hasError: Boolean = false,
) {
    val canLoadMore: Boolean get() = songs.isNotEmpty() && songs.size < total
}

@HiltViewModel
class LeaderboardViewModel @Inject constructor(
    private val search: AggregateSearch,
    private val settingsManager: SettingsManager,
) : ViewModel() {
    private val _state = MutableStateFlow(LeaderboardUiState())
    val state: StateFlow<LeaderboardUiState> = _state.asStateFlow()
    private var loadJob: Job? = null

    init {
        viewModelScope.launch {
            settingsManager.settingsFlow
                .map { settings -> settings.searchSource.takeIf(leaderboardSources::contains) ?: leaderboardSources.first() }
                .distinctUntilChanged()
                .collect { loadBoards(it) }
        }
    }

    fun selectSource(sourceId: String) {
        if (sourceId !in leaderboardSources) return
        viewModelScope.launch { settingsManager.updateSearchSource(sourceId) }
    }

    fun selectBoard(board: LeaderboardItem) {
        val current = _state.value
        if (current.selectedBoard?.id == board.id || board !in current.boards) return
        loadSongs(current.copy(selectedBoard = board, songs = emptyList(), total = 0), page = 1)
    }

    fun refresh() {
        val current = _state.value
        if (current.isRefreshing) return
        if (current.selectedBoard == null) {
            loadBoards(current.selectedSource, refreshing = true)
        } else {
            loadSongs(current.copy(songs = emptyList(), total = 0, isRefreshing = true), page = 1)
        }
    }

    fun loadMore() {
        val current = _state.value
        if (!current.isLoading && current.canLoadMore) loadSongs(current, page = current.page + 1)
    }

    private fun loadBoards(sourceId: String, refreshing: Boolean = false) {
        loadJob?.cancel()
        val request = LeaderboardUiState(selectedSource = sourceId, isRefreshing = refreshing)
        _state.value = request
        loadJob = viewModelScope.launch {
            val boards = withContext(Dispatchers.IO) {
                search.getSource(sourceId)?.getLeaderboards()?.getOrNull()
            }
            val first = boards?.firstOrNull()
            val next = request.copy(boards = boards.orEmpty(), selectedBoard = first)
            if (first == null) {
                _state.value = next.finished(hasError = boards == null)
            } else {
                _state.value = next
                fetchSongs(next, first, page = 1)
            }
        }
    }

    private fun loadSongs(request: LeaderboardUiState, page: Int) {
        val board = request.selectedBoard ?: return
        loadJob?.cancel()
        val loading = request.copy(isLoading = true, hasError = false)
        _state.value = loading
        loadJob = viewModelScope.launch { fetchSongs(loading, board, page) }
    }

    private suspend fun fetchSongs(request: LeaderboardUiState, board: LeaderboardItem, page: Int) {
        val result = withContext(Dispatchers.IO) {
            search.getSource(request.selectedSource)?.getLeaderboardDetail(board.id, page, 100)?.getOrNull()
        }
        _state.value = if (result == null) {
            request.finished(hasError = true)
        } else {
            val songs = if (page == 1) result.list else request.songs + result.list
            val total = if (result.list.isEmpty()) songs.size else maxOf(songs.size, result.total)
            request.finished().copy(songs = songs, total = total, page = page)
        }
    }

    private fun LeaderboardUiState.finished(hasError: Boolean = false) =
        copy(isLoading = false, isRefreshing = false, hasError = hasError)
}
