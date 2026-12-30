package cn.guoyujie666.music.compose.core.music

import cn.guoyujie666.music.compose.core.music.sources.*
import cn.guoyujie666.music.compose.core.model.KnownSources
import cn.guoyujie666.music.compose.core.userapi.UserApiManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.coroutineScope
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AggregateSearch @Inject constructor(
    private val kwSource: KwSource,
    private val kgSource: KgSource,
    private val txSource: TxSource,
    private val wySource: WySource,
    private val mgSource: MgSource,
    private val sourceRegistry: SourceRegistry,
    private val userApiManager: UserApiManager? = null,
) {
    private val sodaSource = SodaSource(
        hasAction = { userApiManager?.hasActiveSodaAction(it) == true },
        activeBridge = { userApiManager?.ensureActiveSodaBridge() },
        isCurrentBridge = { userApiManager?.isActiveSodaBridge(it) == true },
    )
    init {
        // Register built-in sources so SourceRegistry has a complete view
        allSources.forEach { sourceRegistry.register(it) }
    }

    fun getSource(id: String): MusicSource? = when (id) {
        "kw" -> kwSource; "kg" -> kgSource; "tx" -> txSource; "wy" -> wySource; "mg" -> mgSource
        KnownSources.SD -> sodaSource
        else -> null
    }

    val allSources: List<MusicSource> get() = listOf(kwSource, kgSource, txSource, wySource, mgSource, sodaSource)

    fun isSodaActionAvailable(action: String): Boolean = action in setOf(
        "searchMusic", "searchSongList", "hotSearch", "tipSearch", "getSongList", "getSongListDetail",
        "getLeaderboards", "getLeaderboardDetail", "getHotComments", "getNewComments", "lyric", "pic",
    ) || userApiManager?.hasActiveSodaAction(action) == true

    fun discoverySources(action: String = "searchMusic"): List<MusicSource> =
        allSources.filter { if (it.sourceId == KnownSources.SD) isSodaActionAvailable(action) else it.isEnabled }

    suspend fun searchAll(keyword: String, page: Int = 1, limit: Int = 30): List<SearchResult> = coroutineScope {
        discoverySources("searchMusic").map { src ->
            async { src.searchMusic(keyword, page, limit).getOrElse { SearchResult() } }
        }.map { it.await() }
    }

    suspend fun searchOne(sourceId: String, keyword: String, page: Int = 1, limit: Int = 30): SearchResult {
        return getSource(sourceId)?.searchMusic(keyword, page, limit)?.getOrElse { SearchResult() } ?: SearchResult()
    }

    suspend fun searchSongListAll(keyword: String, page: Int = 1): List<SongListItem> = coroutineScope {
        discoverySources("searchSongList").map { src ->
            async { src.searchSongList(keyword, page).getOrElse { emptyList() } }
        }.flatMap { it.await() }
    }

    suspend fun searchSongListOne(sourceId: String, keyword: String, page: Int = 1): List<SongListItem> {
        return getSource(sourceId)?.searchSongList(keyword, page)?.getOrElse { emptyList() } ?: emptyList()
    }

    suspend fun hotSearchAll(): Map<String, List<String>> = coroutineScope {
        discoverySources("hotSearch").map { src ->
            async { src.sourceId to src.hotSearch().getOrElse { emptyList() } }
        }.map { it.await() }.toMap()
    }

    suspend fun hotSearchOne(sourceId: String): List<String> {
        return getSource(sourceId)?.hotSearch()?.getOrElse { emptyList() } ?: emptyList()
    }
}

/** Independent budgets for fallback metadata lookup. Keep normal search and download
 * semantics intact. Kg/Kw use cancellable OkHttp; legacy Tx/Wy/Mg are isolated
 * individually because their existing blocking transports may ignore interruption. */
suspend fun searchFallbackSources(
    sources: List<MusicSource>,
    keyword: String,
    page: Int = 1,
    limit: Int = 20,
    timeoutMs: Long = 6_000L,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
): List<SearchResult> = coroutineScope {
    sources.filter { it.isEnabled }.map { source ->
        async(dispatcher) {
            withTimeoutOrNull(timeoutMs) {
                try {
                    val worker = when (source) {
                        is TxSource -> LegacyFallbackSearchWorkers.tx
                        is WySource -> LegacyFallbackSearchWorkers.wy
                        is MgSource -> LegacyFallbackSearchWorkers.mg
                        else -> null
                    }
                    val result = (if (worker == null) {
                        source.searchMusic(keyword, page, limit)
                    } else {
                        worker.run { source.searchMusic(keyword, page, limit) }
                    }).getOrThrow()
                    currentCoroutineContext().ensureActive()
                    result
                } catch (e: CancellationException) {
                    // A provider may cancel its own inner call; only propagate
                    // cancellation when this search scope itself was cancelled.
                    currentCoroutineContext().ensureActive()
                    SearchResult()
                } catch (_: Exception) {
                    currentCoroutineContext().ensureActive()
                    SearchResult()
                }
            } ?: SearchResult()
        }
    }.map { it.await() }
}
