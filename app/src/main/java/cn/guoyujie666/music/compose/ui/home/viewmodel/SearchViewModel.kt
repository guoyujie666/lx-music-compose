package cn.guoyujie666.music.compose.ui.home.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.KnownSources
import cn.guoyujie666.music.compose.core.music.AggregateSearch
import cn.guoyujie666.music.compose.core.music.MusicSource
import cn.guoyujie666.music.compose.core.music.SongListItem
import cn.guoyujie666.music.compose.core.setting.SettingsManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject

data class SearchUiState(
    val query: String = "",
    val hotSearches: List<String> = emptyList(),
    val suggestions: List<String> = emptyList(),
    val searchHistory: List<String> = emptyList(),
    val results: List<MusicInfo> = emptyList(),
    val total: Int = 0, val page: Int = 1,
    val isLoading: Boolean = false, val isRefreshing: Boolean = false, val isSearching: Boolean = false,
    val hasSearched: Boolean = false,
    val error: String? = null,
    val selectedSource: String = "all",
    val searchType: Int = 0, // 0=music, 1=songlist
    val songlistResults: List<SongListItem> = emptyList(),
    val submittedQuery: String = "",
    val hasMore: Boolean = false,
    val pageError: String? = null,
    val requestId: Long = 0L,
)

@HiltViewModel
class SearchViewModel @Inject constructor(
    private val search: AggregateSearch,
    private val settingsManager: SettingsManager
) : ViewModel() {

    private val _state = MutableStateFlow(SearchUiState())
    val state: StateFlow<SearchUiState> = _state.asStateFlow()
    private var pageJob: Job? = null
    private var hotJob: Job? = null
    private var suggestionJob: Job? = null
    private var failedPage: Int? = null

    /** Levenshtein-based similarity score (ported from RN utils/common similar) */
    private fun similar(a: String, b: String): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        var shorter = a; var longer = b
        if (a.length > b.length) { shorter = b; longer = a }
        val sl = shorter.length; val ll = longer.length
        val mp = IntArray(ll + 1) { it }
        for (i in 1..sl) {
            val ai = shorter[i - 1]
            var lt = mp[0]
            mp[0] = mp[0] + 1
            for (j in 1..ll) {
                val tmp = minOf(mp[j] + 1, mp[j - 1] + 1, lt + if (ai == longer[j - 1]) 0 else 1)
                lt = mp[j]
                mp[j] = tmp
            }
        }
        return 1.0 - (mp[ll].toDouble() / ll)
    }

    /** Sort + deduplicate results by keyword relevance (ported from RN setLists) */
    private fun sortAndDedupe(list: List<MusicInfo>, keyword: String): List<MusicInfo> {
        if (list.isEmpty()) return list
        // Deduplicate by name + singer
        val seen = mutableSetOf<String>()
        val deduped = list.filter { seen.add("${it.name}|${it.singer}") }
        // Sort by similarity to keyword (RN handleSortList)
        if (keyword.isBlank()) return deduped
        return deduped.map { item ->
            item to similar(keyword, "${item.name} ${item.singer}")
        }.sortedByDescending { it.second }.map { it.first }
    }

    init {
        viewModelScope.launch {
            var initial = true
            settingsManager.settingsFlow.map { it.searchSource to it.searchHistoryList }
                .distinctUntilChanged().collect { (savedSource, savedHistory) ->
                    val source = savedSource.takeIf { it in KnownSources.allOnline } ?: KnownSources.ALL
                    val changedSource = state.value.selectedSource != source
                    _state.value = state.value.copy(selectedSource = source, searchHistory = decodeSearchHistory(savedHistory))
                    if (initial || changedSource) loadHotSearch(source)
                    if (changedSource && state.value.hasSearched) startSearch(state.value.submittedQuery)
                    initial = false
                }
        }
    }

    fun onQueryChange(query: String) {
        if (query == state.value.query) return
        suggestionJob?.cancel()
        _state.value = state.value.copy(query = query, suggestions = emptyList())
        if (query.isBlank()) {
            clearResults()
            return
        }
        suggestionJob = viewModelScope.launch {
            delay(250)
            val words = withContext(Dispatchers.IO) {
                searchAttempt { search.getSource(if (state.value.selectedSource == KnownSources.SD) KnownSources.SD else KnownSources.KW)?.tipSearch(query.trim())?.getOrThrow()?.list.orEmpty() }
                    .getOrDefault(emptyList()).filter(String::isNotBlank).distinct().take(8)
            }
            _state.value = state.value.copy(suggestions = words)
        }
    }

    fun selectSource(source: String) {
        if (source !in KnownSources.allOnline && source != KnownSources.ALL) return
        viewModelScope.launch { settingsManager.updateSearchSource(source) }
    }

    fun setSearchType(type: Int) {
        if (type !in 0..1 || state.value.searchType == type) return
        _state.value = state.value.copy(searchType = type)
        if (state.value.hasSearched) startSearch(state.value.submittedQuery)
    }

    private fun loadHotSearch(source: String) {
        hotJob?.cancel()
        _state.value = state.value.copy(hotSearches = emptyList())
        hotJob = viewModelScope.launch {
            val words = withContext(Dispatchers.IO) {
                searchAttempt {
                    if (source == KnownSources.ALL) search.hotSearchAll().values.flatMap { it.take(20) }
                    else search.hotSearchOne(source).take(20)
                }.getOrDefault(emptyList())
            }
            _state.value = state.value.copy(hotSearches = words.filter(String::isNotBlank).distinct())
        }
    }

    fun search(query: String) {
        val term = query.ifBlank { state.value.query }.trim()
        if (term.isEmpty()) return
        suggestionJob?.cancel()
        _state.value = state.value.copy(query = term, suggestions = emptyList())
        updateHistory { (listOf(term) + it).distinct().take(12) }
        startSearch(term)
    }

    private fun startSearch(term: String) {
        val current = state.value
        _state.value = current.copy(
            submittedQuery = term, hasSearched = true, hasMore = false, requestId = current.requestId + 1,
            results = emptyList(), songlistResults = emptyList(), total = 0, page = 1,
        )
        requestPage(1)
    }

    fun loadMore() {
        val current = state.value
        if (!current.hasMore || pageJob?.isActive == true || failedPage != null) return
        requestPage(current.page + 1)
    }

    fun refresh() {
        if (state.value.hasSearched && !state.value.isRefreshing) requestPage(1, refreshing = true)
    }

    fun retry() {
        val page = failedPage ?: return
        requestPage(page, refreshing = page == 1 && (state.value.results.isNotEmpty() || state.value.songlistResults.isNotEmpty()))
    }

    fun clearResults() {
        suggestionJob?.cancel()
        pageJob?.cancel()
        failedPage = null
        val current = state.value
        _state.value = SearchUiState(
            hotSearches = current.hotSearches, searchHistory = current.searchHistory,
            selectedSource = current.selectedSource, searchType = current.searchType,
            requestId = current.requestId + 1,
        )
    }

    private fun requestPage(page: Int, refreshing: Boolean = false) {
        pageJob?.cancel()
        failedPage = null
        val current = state.value
        _state.value = current.copy(
            isSearching = page == 1 && !refreshing, isLoading = page > 1, isRefreshing = refreshing,
            error = null, pageError = null,
        )
        pageJob = viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) { fetchPage(current, page) }
                _state.value = state.value.applySearchPage(current.requestId, page, result)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failedPage = page
                val message = e.message?.takeIf(String::isNotBlank) ?: "Search failed"
                val hasContent = current.results.isNotEmpty() || current.songlistResults.isNotEmpty()
                _state.value = state.value.copy(
                    isSearching = false, isLoading = false, isRefreshing = false,
                    error = message.takeUnless { hasContent }, pageError = message.takeIf { hasContent },
                )
            }
        }
    }

    private suspend fun fetchPage(current: SearchUiState, page: Int): SearchPage {
        val all = current.selectedSource == KnownSources.ALL
        val sources = if (all) search.discoverySources(if (current.searchType == 1) "searchSongList" else "searchMusic") else listOfNotNull(search.getSource(current.selectedSource))
        val term = current.submittedQuery
        if (current.searchType == 1) {
            val incoming = querySources(sources) { it.searchSongList(term, page) }.flatten()
            val previous = if (page == 1) emptyList() else current.songlistResults
            return mergePlaylistPage(previous, incoming)
        }

        val limit = 30
        val incoming = querySources(sources) { it.searchMusic(term, page, limit) }
        val tracks = incoming.flatMap { it.list }
        val previous = if (page == 1) emptyList() else current.results
        val unique = (previous + if (all) sortAndDedupe(tracks, term) else tracks).distinctBy { it.source to it.id }
        val songs = if (all) unique.distinctBy { it.name to it.singer } else unique
        val more = incoming.any { it.list.isNotEmpty() && (page.toLong() * limit < it.total || it.total == 0 && it.list.size >= limit) }
        return SearchPage(songs = songs, total = maxOf(songs.size, incoming.sumOf { it.total.toLong() }.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()), hasMore = more && songs.size > previous.size)
    }

    // AggregateSearch's convenience methods flatten provider failures into empty search results.
    // Keep partial successes, but retain an error for the retry action when every source fails.
    private suspend fun <T> querySources(sources: List<MusicSource>, fetch: suspend (MusicSource) -> Result<T>): List<T> = coroutineScope {
        val responses = sources.map { source -> async { searchAttempt { fetch(source).getOrThrow() } } }.awaitAll()
        val successes = responses.filter { it.isSuccess }.map { it.getOrThrow() }
        if (successes.isEmpty()) responses.firstOrNull()?.getOrThrow()
        successes
    }

    private fun updateHistory(transform: (List<String>) -> List<String>) {
        viewModelScope.launch {
            settingsManager.updateSearchHistory { encodeSearchHistory(transform(decodeSearchHistory(it))) }
        }
    }

    fun removeHistory(word: String) = updateHistory { it - word }

    fun clearHistory() = updateHistory { emptyList() }
}

internal data class SearchPage(
    val songs: List<MusicInfo> = emptyList(),
    val playlists: List<SongListItem> = emptyList(),
    val total: Int,
    val hasMore: Boolean,
)

internal fun SearchUiState.applySearchPage(generation: Long, page: Int, result: SearchPage): SearchUiState {
    if (generation != requestId) return this
    return copy(
        results = result.songs, songlistResults = result.playlists, page = page,
        total = result.total, hasMore = result.hasMore,
        isSearching = false, isLoading = false, isRefreshing = false,
    )
}

internal fun mergePlaylistPage(previous: List<SongListItem>, incoming: List<SongListItem>): SearchPage {
    val playlists = (previous + incoming).filter { it.id.isNotBlank() }.distinctBy { it.source to it.id }
    return SearchPage(playlists = playlists, total = playlists.size, hasMore = playlists.size > previous.size)
}

internal fun decodeSearchHistory(value: String): List<String> =
    runCatching { Json.decodeFromString<List<String>>(value) }.getOrDefault(emptyList())

internal fun encodeSearchHistory(history: List<String>): String = Json.encodeToString(history)

private inline fun <T> searchAttempt(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Result.failure(e)
}
