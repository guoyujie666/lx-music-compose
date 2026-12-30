package cn.guoyujie666.music.compose.wear.discover

import cn.guoyujie666.music.compose.core.model.KnownSources
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.music.AggregateSearch
import cn.guoyujie666.music.compose.core.music.LeaderboardItem
import cn.guoyujie666.music.compose.core.music.SongListDetailInfo
import cn.guoyujie666.music.compose.core.music.SongListItem
import cn.guoyujie666.music.compose.core.music.SongListTag
import cn.guoyujie666.music.compose.core.setting.SettingsManager
import cn.guoyujie666.music.compose.core.songlist.SongListManager
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class WearSearchTab {
    Songs,
    SongLists,
}

internal data class WearSearchUiState(
    val query: String = "",
    val tab: WearSearchTab = WearSearchTab.Songs,
    val source: String = KnownSources.ALL,
    val hotKeywords: List<String> = emptyList(),
    val history: List<String> = emptyList(),
    val songResults: List<MusicInfo> = emptyList(),
    val listResults: List<SongListItem> = emptyList(),
    val page: Int = 1,
    val hasMore: Boolean = false,
    val isLoading: Boolean = false,
    val searched: Boolean = false,
    val needsSodaScript: Boolean = false,
) {
    fun withoutQuery() = WearSearchUiState(
        tab = tab,
        source = source,
        history = history,
        hotKeywords = hotKeywords,
        needsSodaScript = needsSodaScript,
    )
}

internal data class WearPlazaUiState(
    val source: String = KnownSources.WY,
    val sortId: String = "hot",
    val tags: List<SongListTag> = emptyList(),
    val selectedTagId: String = "",
    val selectedTagName: String = "",
    val items: List<SongListItem> = emptyList(),
    val needsSodaScript: Boolean = false,
    val page: Int = 1,
    val hasMore: Boolean = false,
    val isLoading: Boolean = false,
)

internal data class WearOnlinePlaylistUiState(
    val source: String = KnownSources.WY,
    val listId: String = "",
    val info: SongListDetailInfo = SongListDetailInfo(),
    val songs: List<MusicInfo> = emptyList(),
    val page: Int = 1,
    val hasMore: Boolean = false,
    val isLoading: Boolean = false,
    val isCollected: Boolean = false,
    val needsSodaScript: Boolean = false,
)

internal data class WearLeaderboardUiState(
    val source: String = KnownSources.WY,
    val boards: List<LeaderboardItem> = emptyList(),
    val isLoadingBoards: Boolean = false,
    val selectedBoard: LeaderboardItem? = null,
    val songs: List<MusicInfo> = emptyList(),
    val page: Int = 1,
    val hasMore: Boolean = false,
    val isLoadingSongs: Boolean = false,
    val needsSodaScript: Boolean = false,
)

internal fun parseSongListInput(raw: String, fallbackSource: String): Pair<String, String>? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null

    // Detect platform from share links
    val detectedSource = when {
        trimmed.contains("163.com", ignoreCase = true) -> KnownSources.WY
        trimmed.contains("qq.com", ignoreCase = true) -> KnownSources.TX
        trimmed.contains("kugou.com", ignoreCase = true) -> KnownSources.KG
        trimmed.contains("kuwo.cn", ignoreCase = true) -> KnownSources.KW
        trimmed.contains("migu.cn", ignoreCase = true) -> KnownSources.MG
        else -> fallbackSource
    }

    // Common URL patterns: ?id=12345, /playlist/12345, /details/12345, /playlist_detail/12345
    val queryId = Regex("""[?&](?:id|disstid|pid|global_collection_id)=([A-Za-z0-9_\-]+)""", RegexOption.IGNORE_CASE)
        .find(trimmed)?.groupValues?.get(1)
    if (!queryId.isNullOrBlank()) return detectedSource to queryId

    val pathId = Regex("""/(?:playlist|playlist_detail|details|special/single)/([A-Za-z0-9_\-]+)""", RegexOption.IGNORE_CASE)
        .find(trimmed)?.groupValues?.get(1)
    if (!pathId.isNullOrBlank()) return detectedSource to pathId

    // Fallback: plain ID token (digits or alphanumeric ID)
    val plainId = trimmed.takeIf { !it.contains("://") && !it.contains(" ") }
    return plainId?.let { detectedSource to it }
}

internal fun formatPlayCount(count: Long): String = when {
    count <= 0L -> ""
    count >= 100_000_000L -> "%.1f亿".format(count / 100_000_000.0)
    count >= 10_000L -> "%.1f万".format(count / 10_000.0)
    else -> count.toString()
}

internal fun nextSearchSource(current: String): String {
    val order = listOf(KnownSources.ALL) + KnownSources.allOnline
    val idx = order.indexOf(current).takeIf { it >= 0 } ?: 0
    return order[(idx + 1) % order.size]
}

internal fun nextOnlinePlatform(current: String): String {
    val order = KnownSources.allOnline
    val idx = order.indexOf(current).takeIf { it >= 0 } ?: 0
    return order[(idx + 1) % order.size]
}

@Singleton
internal class WearDiscoverController @Inject constructor(
    private val aggregateSearch: AggregateSearch,
    private val settingsManager: SettingsManager,
    private val songListManager: SongListManager,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _searchState = MutableStateFlow(WearSearchUiState())
    val searchState: StateFlow<WearSearchUiState> = _searchState.asStateFlow()

    private val _plazaState = MutableStateFlow(WearPlazaUiState())
    val plazaState: StateFlow<WearPlazaUiState> = _plazaState.asStateFlow()

    private val _onlinePlaylistState = MutableStateFlow(WearOnlinePlaylistUiState())
    val onlinePlaylistState: StateFlow<WearOnlinePlaylistUiState> = _onlinePlaylistState.asStateFlow()

    private val _leaderboardState = MutableStateFlow(WearLeaderboardUiState())
    val leaderboardState: StateFlow<WearLeaderboardUiState> = _leaderboardState.asStateFlow()

    private var searchJob: Job? = null
    private var hotSearchJob: Job? = null
    private var plazaJob: Job? = null
    private var playlistDetailJob: Job? = null
    private var boardJob: Job? = null

    init {
        scope.launch {
            val saved = runCatching { settingsManager.settingsFlow.first() }.getOrNull()
            if (saved != null) {
                val history = saved.searchHistoryList.split("\n").map(String::trim).filter(String::isNotEmpty)
                _searchState.update { it.copy(history = history) }
            }
        }
    }

    private fun needsSoda(source: String, action: String): Boolean =
        source == KnownSources.SD && !aggregateSearch.isSodaActionAvailable(action)

    private fun searchAction(tab: WearSearchTab) = if (tab == WearSearchTab.Songs) "searchMusic" else "searchSongList"

    // ── Search ───────────────────────────────────────────────────────────────

    fun ensureHotSearchLoaded() {
        val current = _searchState.value
        if (current.hotKeywords.isNotEmpty() || hotSearchJob?.isActive == true) return
        hotSearchJob = scope.launch {
            val hot = if (current.source == KnownSources.ALL) {
                aggregateSearch.hotSearchAll().values.flatten().distinct().take(12)
            } else {
                aggregateSearch.hotSearchOne(current.source).distinct().take(12)
            }
            _searchState.update {
                if (isActive && it.source == current.source) it.copy(hotKeywords = hot, needsSodaScript = needsSoda(it.source, searchAction(it.tab))) else it
            }
        }
    }

    fun setSearchTab(tab: WearSearchTab) {
        val prev = _searchState.value
        if (prev.tab == tab) return
        _searchState.update { it.copy(tab = tab, needsSodaScript = needsSoda(it.source, searchAction(tab))) }
        if (prev.query.isNotBlank()) {
            search(prev.query, reset = true)
        }
    }

    fun cycleSearchSource() {
        hotSearchJob?.cancel()
        val next = nextSearchSource(_searchState.value.source)
        _searchState.update { it.copy(source = next, hotKeywords = emptyList(), needsSodaScript = needsSoda(next, searchAction(it.tab))) }
        ensureHotSearchLoaded()
        if (_searchState.value.query.isNotBlank()) {
            search(_searchState.value.query, reset = true)
        }
    }

    suspend fun fetchSuggestions(source: String, keyword: String): List<String> = withContext(Dispatchers.IO) {
        val platform = if (source == KnownSources.ALL) KnownSources.WY else source
        aggregateSearch.getSource(platform)?.tipSearch(keyword)?.getOrNull()?.list.orEmpty()
    }

    fun clearSearch() {
        searchJob?.cancel()
        _searchState.update { it.withoutQuery() }
        ensureHotSearchLoaded()
    }

    fun clearHistory() {
        _searchState.update { it.copy(history = emptyList()) }
        scope.launch {
            runCatching { settingsManager.updateSearchHistory { "" } }
        }
    }

    fun search(keyword: String, reset: Boolean = true) {
        val trimmed = keyword.trim()
        if (trimmed.isEmpty()) return
        searchJob?.cancel()
        val state = _searchState.value
        val nextPage = if (reset) 1 else state.page + 1

        if (reset) {
            val updatedHistory = (listOf(trimmed) + state.history.filterNot { it.equals(trimmed, ignoreCase = true) }).take(10)
            _searchState.update {
                it.copy(
                    query = trimmed,
                    history = updatedHistory,
                    songResults = emptyList(),
                    listResults = emptyList(),
                    page = 1,
                    hasMore = false,
                    isLoading = true,
                    searched = true,
                    needsSodaScript = needsSoda(it.source, searchAction(it.tab)),
                )
            }
            scope.launch {
                runCatching { settingsManager.updateSearchHistory { updatedHistory.joinToString("\n") } }
            }
        } else {
            _searchState.update { it.copy(isLoading = true) }
        }

        searchJob = scope.launch {
            when (state.tab) {
                WearSearchTab.Songs -> {
                    val pages = if (state.source == KnownSources.ALL) {
                        aggregateSearch.searchAll(trimmed, page = nextPage, limit = 15)
                    } else {
                        listOf(aggregateSearch.searchOne(state.source, trimmed, page = nextPage, limit = 20))
                    }
                    val fetched = pages.flatMap { it.list }
                    _searchState.update { cur ->
                        // Some providers return a Result even after cancellation.
                        if (!isActive) return@update cur
                        val previous = if (reset) emptyList() else cur.songResults
                        val merged = (previous + fetched).distinctBy { "${it.source}:${it.id}" }
                        val sdHasMore = pages.any {
                            it.list.isNotEmpty() && if (it.total > 0) nextPage.toLong() * it.limit < it.total else it.list.size >= it.limit
                        }
                        cur.copy(
                            songResults = merged,
                            page = nextPage,
                            hasMore = merged.size > previous.size &&
                                (if (state.source == KnownSources.SD) sdHasMore else fetched.size >= 10),
                            needsSodaScript = needsSoda(state.source, "searchMusic"),
                            isLoading = false,
                        )
                    }
                }
                WearSearchTab.SongLists -> {
                    val fetched = if (state.source == KnownSources.ALL) {
                        aggregateSearch.searchSongListAll(trimmed, page = nextPage)
                    } else {
                        aggregateSearch.searchSongListOne(state.source, trimmed, page = nextPage)
                    }
                    _searchState.update { cur ->
                        // Some providers return a Result even after cancellation.
                        if (!isActive) return@update cur
                        val previous = if (reset) emptyList() else cur.listResults
                        val merged = (previous + fetched).distinctBy { "${it.source}:${it.id}" }
                        cur.copy(
                            listResults = merged,
                            page = nextPage,
                            hasMore = merged.size > previous.size && fetched.size >= 10,
                            needsSodaScript = needsSoda(state.source, "searchSongList"),
                            isLoading = false,
                        )
                    }
                }
            }
        }
    }

    // ── Songlist Plaza ───────────────────────────────────────────────────────

    fun loadPlaza(reset: Boolean = true) {
        plazaJob?.cancel()
        val prev = _plazaState.value
        val nextPage = if (reset) 1 else prev.page + 1
        _plazaState.update {
            if (reset) it.copy(items = emptyList(), page = 1, hasMore = false, isLoading = true)
            else it.copy(isLoading = true)
        }
        plazaJob = scope.launch {
            val src = aggregateSearch.getSource(prev.source)
            val tags = if (prev.tags.isEmpty() && src != null) {
                src.getSongListTags().getOrElse { emptyList() }
            } else prev.tags
            val items = src?.getSongList(prev.sortId, prev.selectedTagId, nextPage)
                ?.getOrElse { emptyList() }.orEmpty()
                .map { item -> if (item.source.isBlank()) item.copy(source = prev.source) else item }
            _plazaState.update { cur ->
                if (!isActive || cur.source != prev.source) return@update cur
                val previous = if (reset) emptyList() else cur.items
                val merged = (previous + items).distinctBy { "${it.source}:${it.id}" }
                cur.copy(
                    tags = tags,
                    items = merged,
                    page = nextPage,
                    hasMore = merged.size > previous.size && items.size >= 10,
                    needsSodaScript = needsSoda(prev.source, "getSongList"),
                    isLoading = false,
                )
            }
        }
    }

    fun cyclePlazaSource() {
        val next = nextOnlinePlatform(_plazaState.value.source)
        _plazaState.update {
            it.copy(source = next, tags = emptyList(), selectedTagId = "", selectedTagName = "", needsSodaScript = needsSoda(next, "getSongList"))
        }
        loadPlaza(reset = true)
    }

    fun togglePlazaSort() {
        val nextSort = if (_plazaState.value.sortId == "hot") "new" else "hot"
        _plazaState.update { it.copy(sortId = nextSort) }
        loadPlaza(reset = true)
    }

    fun selectPlazaTag(tagId: String, tagName: String) {
        _plazaState.update { it.copy(selectedTagId = tagId, selectedTagName = tagName) }
        loadPlaza(reset = true)
    }

    // ── Online Playlist Detail ───────────────────────────────────────────────

    fun openOnlinePlaylist(source: String, listId: String, titleHint: String = "", picHint: String? = null) {
        playlistDetailJob?.cancel()
        val existingCollected = songListManager.lists.value.any { it.source == source && it.sourceListId == listId }
        _onlinePlaylistState.value = WearOnlinePlaylistUiState(
            source = source,
            listId = listId,
            info = SongListDetailInfo(name = titleHint, pic = picHint),
            songs = emptyList(),
            page = 1,
            hasMore = false,
            isLoading = true,
            isCollected = existingCollected,
            needsSodaScript = needsSoda(source, "getSongListDetail"),
        )
        loadOnlinePlaylistPage(source, listId, page = 1, reset = true)
    }

    fun loadMoreOnlinePlaylist() {
        val cur = _onlinePlaylistState.value
        if (cur.isLoading || !cur.hasMore) return
        loadOnlinePlaylistPage(cur.source, cur.listId, page = cur.page + 1, reset = false)
    }

    private fun loadOnlinePlaylistPage(source: String, listId: String, page: Int, reset: Boolean) {
        playlistDetailJob?.cancel()
        _onlinePlaylistState.update { it.copy(isLoading = true) }
        playlistDetailJob = scope.launch {
            val detail = aggregateSearch.getSource(source)
                ?.getSongListDetail(listId, page = page, limit = 50)
                ?.getOrNull()
            _onlinePlaylistState.update { cur ->
                if (!isActive || cur.source != source || cur.listId != listId) return@update cur
                if (detail == null) {
                    cur.copy(isLoading = false, hasMore = false, needsSodaScript = needsSoda(source, "getSongListDetail"))
                } else {
                    val merged = (if (reset) emptyList() else cur.songs) + detail.list
                    cur.copy(
                        info = detail.info.copy(
                            name = detail.info.name.ifBlank { cur.info.name },
                            pic = detail.info.pic ?: cur.info.pic,
                        ),
                        songs = merged.distinctBy { it.id },
                        page = page,
                        hasMore = detail.list.any { it.id !in (if (reset) emptyList() else cur.songs.map { s -> s.id }) } && merged.distinctBy { it.id }.size < detail.total,
                        needsSodaScript = false,
                        isLoading = false,
                    )
                }
            }
        }
    }

    fun toggleCollectOnlinePlaylist(): Boolean {
        val cur = _onlinePlaylistState.value
        if (cur.listId.isBlank()) return false
        val existing = songListManager.lists.value.firstOrNull {
            it.source == cur.source && it.sourceListId == cur.listId
        }
        return if (existing != null) {
            songListManager.deleteList(existing.id)
            _onlinePlaylistState.update { it.copy(isCollected = false) }
            false
        } else {
            val created = songListManager.createList(
                name = cur.info.name.ifBlank { cur.listId },
                source = cur.source,
                sourceListId = cur.listId,
            )
            if (cur.songs.isNotEmpty()) {
                songListManager.setSongs(created.id, cur.songs)
            }
            _onlinePlaylistState.update { it.copy(isCollected = true) }
            true
        }
    }

    fun syncCollectedOnlinePlaylist() {
        val cur = _onlinePlaylistState.value
        val existing = songListManager.lists.value.firstOrNull {
            it.source == cur.source && it.sourceListId == cur.listId
        } ?: return
        if (cur.songs.isNotEmpty()) {
            songListManager.setSongs(existing.id, cur.songs)
        }
    }

    // ── Leaderboards ─────────────────────────────────────────────────────────

    fun loadLeaderboards(source: String = _leaderboardState.value.source) {
        boardJob?.cancel()
        _leaderboardState.update { it.copy(source = source, boards = emptyList(), isLoadingBoards = true, needsSodaScript = needsSoda(source, "getLeaderboards")) }
        boardJob = scope.launch {
            val boards = aggregateSearch.getSource(source)?.getLeaderboards()?.getOrElse { emptyList() }.orEmpty()
            _leaderboardState.update { if (!isActive || it.source != source) it else it.copy(boards = boards, isLoadingBoards = false, needsSodaScript = needsSoda(source, "getLeaderboards")) }
        }
    }

    fun cycleLeaderboardSource() {
        loadLeaderboards(nextOnlinePlatform(_leaderboardState.value.source))
    }

    fun openLeaderboardDetail(board: LeaderboardItem) {
        boardJob?.cancel()
        _leaderboardState.update {
            it.copy(
                selectedBoard = board,
                songs = emptyList(),
                page = 1,
                hasMore = false,
                isLoadingSongs = true,
                needsSodaScript = needsSoda(it.source, "getLeaderboardDetail"),
            )
        }
        loadLeaderboardSongs(page = 1, reset = true)
    }

    fun loadMoreLeaderboardSongs() {
        val cur = _leaderboardState.value
        if (cur.isLoadingSongs || !cur.hasMore) return
        loadLeaderboardSongs(page = cur.page + 1, reset = false)
    }

    private fun loadLeaderboardSongs(page: Int, reset: Boolean) {
        val cur = _leaderboardState.value
        val board = cur.selectedBoard ?: return
        boardJob?.cancel()
        _leaderboardState.update { it.copy(isLoadingSongs = true) }
        boardJob = scope.launch {
            val res = aggregateSearch.getSource(cur.source)
                ?.getLeaderboardDetail(board.id, page = page, limit = 30)
                ?.getOrNull()
            _leaderboardState.update { state ->
                if (!isActive || state.source != cur.source || state.selectedBoard?.id != board.id) return@update state
                val list = res?.list.orEmpty()
                val previous = if (reset) emptyList() else state.songs
                val merged = (previous + list).distinctBy { it.id }
                state.copy(
                    songs = merged,
                    page = page,
                    hasMore = merged.size > previous.size && (res?.total ?: 0) > merged.size,
                    needsSodaScript = needsSoda(cur.source, "getLeaderboardDetail"),
                    isLoadingSongs = false,
                )
            }
        }
    }
}
