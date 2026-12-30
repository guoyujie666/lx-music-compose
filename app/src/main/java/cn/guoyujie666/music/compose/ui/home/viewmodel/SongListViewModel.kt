package cn.guoyujie666.music.compose.ui.home.viewmodel

import cn.guoyujie666.music.compose.core.model.KnownSources
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cn.guoyujie666.music.compose.core.music.AggregateSearch
import cn.guoyujie666.music.compose.core.music.MusicSource
import cn.guoyujie666.music.compose.core.music.SongListItem
import cn.guoyujie666.music.compose.core.music.SongListTag
import cn.guoyujie666.music.compose.core.setting.SettingsManager
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal val songListSourceIds = KnownSources.allOnline

private fun SongListItem.browseKey() = "$source:$id"

private fun defaultSongListSort(source: String): String = when (source) {
    "kg", "tx" -> "5"
    "mg" -> "1"
    else -> "hot"
}

data class SongListUiState(
    val selectedSource: String = songListSourceIds.first(),
    val selectedSort: String = defaultSongListSort(selectedSource),
    val selectedTagId: String = "",
    val tags: List<SongListTag> = emptyList(),
    val isLoadingTags: Boolean = true,
    val items: List<SongListItem> = emptyList(),
    val page: Int = 1,
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val error: String? = null,
    val hasMore: Boolean = false,
)

@HiltViewModel
class SongListViewModel @Inject constructor(
    private val search: AggregateSearch,
    private val settingsManager: SettingsManager,
) : ViewModel() {
    private val _state = MutableStateFlow(SongListUiState())
    val state: StateFlow<SongListUiState> = _state.asStateFlow()

    private var listJob: Job? = null
    private var tagsJob: Job? = null
    private var failedPage: Int? = null
    private var tagsFailed = false

    init {
        viewModelScope.launch {
            settingsManager.settingsFlow
                .map { it.searchSource.takeIf(songListSourceIds::contains) ?: songListSourceIds.first() }
                .distinctUntilChanged()
                .collect { sourceId ->
                    requestPage(SongListUiState(selectedSource = sourceId), page = 1)
                    requestTags(sourceId)
                }
        }
    }

    fun selectSource(sourceId: String) {
        if (sourceId !in songListSourceIds) return
        viewModelScope.launch { settingsManager.updateSearchSource(sourceId) }
    }

    fun selectSort(sortId: String) {
        val current = _state.value
        if (current.selectedSort == sortId) return
        requestPage(current.copy(selectedSort = sortId, items = emptyList(), page = 1, hasMore = false), page = 1)
    }

    fun selectTag(tagId: String) {
        val current = _state.value
        if (current.selectedTagId == tagId) return
        requestPage(current.copy(selectedTagId = tagId, items = emptyList(), page = 1, hasMore = false), page = 1)
    }

    fun refresh() {
        val current = _state.value
        if (current.isRefreshing) return
        requestPage(current, page = 1, refreshing = true)
        if (tagsFailed) requestTags(current.selectedSource)
    }

    fun loadNextPage() {
        val current = _state.value
        if (current.isLoading || current.error != null || !current.hasMore) return
        requestPage(current, page = current.page + 1)
    }

    fun retry() {
        val current = _state.value
        if (!current.isLoading) failedPage?.let { requestPage(current, page = it) }
        if (tagsFailed) requestTags(current.selectedSource)
    }

    private fun requestTags(sourceId: String) {
        tagsJob?.cancel()
        tagsFailed = false
        _state.value = _state.value.copy(isLoadingTags = true)
        tagsJob = viewModelScope.launch {
            val tags = try {
                withContext(Dispatchers.IO) { source(sourceId).getSongListTags().getOrThrow() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ensureActive()
                tagsFailed = true
                _state.value = _state.value.copy(isLoadingTags = false)
                return@launch
            }
            ensureActive()
            _state.value = _state.value.copy(tags = tags, isLoadingTags = false)
        }
    }

    private fun requestPage(filter: SongListUiState, page: Int, refreshing: Boolean = false) {
        listJob?.cancel()
        failedPage = null
        _state.value = filter.copy(isLoading = true, isRefreshing = refreshing, error = null)
        listJob = viewModelScope.launch {
            val results = try {
                withContext(Dispatchers.IO) {
                    source(filter.selectedSource).getSongList(filter.selectedSort, filter.selectedTagId, page).getOrThrow()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ensureActive()
                failedPage = page
                _state.value = _state.value.copy(
                    isLoading = false,
                    isRefreshing = false,
                    error = e.message?.takeIf { it.isNotBlank() } ?: "Failed to load playlists",
                )
                return@launch
            }
            ensureActive()
            val previousItems = if (page == 1) emptyList() else filter.items
            val previousKeys = previousItems.mapTo(HashSet(), SongListItem::browseKey)
            val newItems = results.filter { it.id.isNotBlank() && previousKeys.add(it.browseKey()) }
            // Kuwo's digest-43 categories return their entire list in one response.
            val singlePage = filter.selectedSource == "kw" && filter.selectedTagId.substringAfter('-', "") == "43"
            _state.value = _state.value.copy(
                items = previousItems + newItems,
                page = page,
                hasMore = newItems.isNotEmpty() && !singlePage,
                isLoading = false,
                isRefreshing = false,
            )
        }
    }

    private fun source(sourceId: String): MusicSource = checkNotNull(search.getSource(sourceId)) {
        "Unknown playlist source: $sourceId"
    }
}
