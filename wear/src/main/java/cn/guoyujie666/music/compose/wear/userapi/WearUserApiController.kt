package cn.guoyujie666.music.compose.wear.userapi

import android.net.Uri
import androidx.media3.common.MediaItem
import cn.guoyujie666.music.compose.core.model.KnownQualities
import cn.guoyujie666.music.compose.core.player.playbackFallbackQualities
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.KnownSources
import cn.guoyujie666.music.compose.core.model.isSodaSource
import cn.guoyujie666.music.compose.core.model.canonicalizeSodaAlias
import cn.guoyujie666.music.compose.core.model.hasUsableSodaIdentity
import cn.guoyujie666.music.compose.core.model.Quality
import cn.guoyujie666.music.compose.core.model.UserApiInfo
import cn.guoyujie666.music.compose.core.model.UserApiStatus
import cn.guoyujie666.music.compose.core.model.UserApiUpdateAlert
import cn.guoyujie666.music.compose.core.music.AggregateSearch
import cn.guoyujie666.music.compose.core.music.searchFallbackSources
import cn.guoyujie666.music.compose.core.player.FastSourceFallback
import cn.guoyujie666.music.compose.core.player.FastSourceRateLimitException
import cn.guoyujie666.music.compose.core.player.isSourceRateLimited
import cn.guoyujie666.music.compose.core.music.SourceRegistry
import cn.guoyujie666.music.compose.core.userapi.UserApiManager
import cn.guoyujie666.music.compose.core.userapi.UserApiUrlImportState
import cn.guoyujie666.music.compose.core.userapi.downloadUserApiScript
import cn.guoyujie666.music.compose.core.userapi.UserApiSourceBridge
import cn.guoyujie666.music.compose.wear.buildOnlineMediaItem
import cn.guoyujie666.music.compose.wear.download.downloadLyrics
import cn.guoyujie666.music.compose.wear.library.toPlayableMediaItem
import cn.guoyujie666.music.compose.wear.onlineCoverUrl
import io.ktor.client.HttpClient
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal data class WearUserApiUiState(
    val apis: List<UserApiInfo> = emptyList(),
    val activeId: String? = null,
    val status: UserApiStatus = UserApiStatus(status = false),
    val isEngineLoaded: Boolean = false,
    val updateAlert: UserApiUpdateAlert? = null,
    val isImporting: Boolean = false,
    val feedbackMessage: String? = null,
    val urlImportState: UserApiUrlImportState = UserApiUrlImportState.Idle,
)

internal sealed interface WearResolveUrlResult {
    data class Resolved(
        val mediaItem: MediaItem,
        val resolvedSong: MusicInfo,
        val switchedSource: Boolean = false,
        val quality: Quality? = null,
    ) : WearResolveUrlResult
    data object NoCustomSource : WearResolveUrlResult
    data class Failed(val reason: String, val rateLimited: Boolean = false) : WearResolveUrlResult
}

internal fun parseUserApiScriptHeader(script: String, fallbackName: String = "Custom Source"): UserApiInfo {
    val headerRegex = Regex("""/\*[*\s]*?([^*]+|\*+[^/])*?\*/""")
    val match = headerRegex.find(script.trimStart())
    val meta = mutableMapOf<String, String>()
    if (match != null) {
        Regex("""\*\s*@(\w+)\s+(.+)""").findAll(match.value).forEach { m ->
            meta[m.groupValues[1].lowercase()] = m.groupValues[2].trim()
        }
    }
    val id = "user_api_${(100..999).random()}_${System.currentTimeMillis()}"
    val resolvedName = meta["name"]?.takeIf(String::isNotBlank)?.take(28)
        ?: fallbackName.removeSuffix(".js").ifBlank { "Custom Source" }.take(28)
    return UserApiInfo(
        id = id,
        name = resolvedName,
        description = meta["description"]?.take(48).orEmpty(),
        version = meta["version"]?.take(16).orEmpty().ifBlank { "1.0.0" },
        author = meta["author"]?.take(24).orEmpty(),
        homepage = meta["homepage"].orEmpty(),
        allowShowUpdateAlert = true,
    )
}

internal fun scoreCrossSourceMatch(origin: MusicInfo, candidate: MusicInfo): Int {
    if (candidate.source == origin.source && candidate.id == origin.id) return -1
    val targetName = normalizeText(origin.name)
    val candName = normalizeText(candidate.name)
    val targetSinger = normalizeText(origin.singer)
    val candSinger = normalizeText(candidate.singer)
    var score = 0
    when {
        candName == targetName -> score += 60
        candName.contains(targetName) || targetName.contains(candName) -> score += 35
        else -> return 0
    }
    when {
        targetSinger.isNotEmpty() && candSinger == targetSinger -> score += 40
        targetSinger.isNotEmpty() && (candSinger.contains(targetSinger) || targetSinger.contains(candSinger)) -> score += 25
    }
    if (origin.meta.albumName.isNotBlank() &&
        normalizeText(origin.meta.albumName) == normalizeText(candidate.meta.albumName)
    ) {
        score += 10
    }
    return score
}

private fun normalizeText(raw: String): String =
    raw.trim().lowercase().replace(Regex("[\\s()（）\\[\\]【】\\-_·]+"), "")

/**
 * Manages user-imported custom JS audio sources on Wear OS.
 *
 * Strictly enforces the no-built-in-playable-source policy: online audio URLs are resolved
 * exclusively through a user-imported [UserApiSourceBridge]. To keep watch RAM low, QuickJS is
 * initialized on demand and automatically released after [IDLE_ENGINE_RELEASE_MS] of inactivity.
 */
@Singleton
internal class WearUserApiController @Inject constructor(
    private val userApiManager: UserApiManager,
    private val sourceRegistry: SourceRegistry,
    private val aggregateSearch: AggregateSearch,
    private val httpClient: HttpClient,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeIdFlow = MutableStateFlow(userApiManager.getActiveId())
    private val importingFlow = MutableStateFlow(false)
    private val urlImportFlow = MutableStateFlow<UserApiUrlImportState>(UserApiUrlImportState.Idle)
    private val feedbackFlow = MutableStateFlow<String?>(null)
    private var idleReleaseJob: Job? = null

    private val _uiState = MutableStateFlow(snapshot())
    val uiState: StateFlow<WearUserApiUiState> = _uiState.asStateFlow()

    init {
        scope.launch {
            combine(
                userApiManager.apiList,
                userApiManager.status,
                userApiManager.updateAlert,
                activeIdFlow,
                combine(importingFlow, urlImportFlow) { importing, urlState -> importing to urlState },
            ) { apis, status, alert, activeId, (importing, urlState) ->
                WearUserApiUiState(
                    apis = apis,
                    activeId = activeId,
                    status = status,
                    isEngineLoaded = userApiManager.getActiveSourceIds().isNotEmpty(),
                    updateAlert = alert,
                    isImporting = importing,
                    feedbackMessage = feedbackFlow.value,
                    urlImportState = urlState,
                )
            }.collect { _uiState.value = it }
        }
    }

    private fun snapshot(): WearUserApiUiState = WearUserApiUiState(
        apis = userApiManager.apiList.value,
        activeId = activeIdFlow.value,
        status = userApiManager.status.value,
        isEngineLoaded = userApiManager.getActiveSourceIds().isNotEmpty(),
        updateAlert = userApiManager.updateAlert.value,
        isImporting = importingFlow.value,
        feedbackMessage = feedbackFlow.value,
        urlImportState = urlImportFlow.value,
    )

    fun selectSource(apiId: String) {
        activeIdFlow.value = apiId
        userApiManager.setActiveId(apiId)
        scope.launch {
            userApiManager.switchToSource(apiId)
            scheduleIdleRelease()
            _uiState.update { it.copy(isEngineLoaded = userApiManager.getActiveSourceIds().isNotEmpty()) }
        }
    }

    fun removeSource(apiId: String) {
        if (activeIdFlow.value == apiId) {
            activeIdFlow.value = null
            idleReleaseJob?.cancel()
        }
        userApiManager.removeApi(apiId)
        _uiState.value = snapshot()
    }

    fun releaseIdleEngineNow() {
        idleReleaseJob?.cancel()
        val activeId = activeIdFlow.value ?: return
        userApiManager.unloadApi(activeId)
        _uiState.update { it.copy(isEngineLoaded = false) }
    }

    fun tryOriginalLinkUpdate(alert: UserApiUpdateAlert) {
        userApiManager.tryOriginalLinkUpdate(alert)
        if (userApiManager.updateAlert.value?.isUpdating == true) {
            idleReleaseJob?.cancel()
            scope.launch {
                userApiManager.updateAlert.first { it?.isUpdating != true }
                if (activeIdFlow.value != null) scheduleIdleRelease()
            }
        }
    }

    fun clearUrlImportState() {
        if (urlImportFlow.value != UserApiUrlImportState.Loading) urlImportFlow.value = UserApiUrlImportState.Idle
    }

    fun dismissUpdateAlert() {
        userApiManager.dismissUpdateAlert()
    }

    suspend fun importFromFile(file: File): Result<UserApiInfo> = withContext(Dispatchers.IO) {
        if (!importingFlow.compareAndSet(false, true)) return@withContext Result.failure(IllegalStateException("Import already running"))
        try {
            if (!file.exists() || !file.isFile) {
                return@withContext Result.failure<UserApiInfo>(IllegalArgumentException("File not found"))
            }
            if (file.length() > MAX_SCRIPT_BYTES) {
                return@withContext Result.failure<UserApiInfo>(IllegalArgumentException("Script too large"))
            }
            val script = file.readText(Charsets.UTF_8)
            if (script.isBlank()) {
                return@withContext Result.failure<UserApiInfo>(IllegalArgumentException("Empty script"))
            }
            importScriptContent(script, file.name)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            importingFlow.value = false
            _uiState.value = snapshot()
        }
    }

    suspend fun importFromUrl(rawUrl: String): Result<UserApiInfo> = withContext(Dispatchers.IO) {
        if (!importingFlow.compareAndSet(false, true)) return@withContext Result.failure(IllegalStateException("Import already running"))
        urlImportFlow.value = UserApiUrlImportState.Loading
        try {
            val download = downloadUserApiScript(rawUrl)
            val fallback = Uri.parse(download.originalUrl).lastPathSegment ?: "URL Source"
            val result = importScriptContent(download.script, fallback, download.originalUrl)
            urlImportFlow.value = result.fold(
                onSuccess = { UserApiUrlImportState.Success },
                onFailure = { UserApiUrlImportState.Failed(it.message ?: "Import failed") },
            )
            result
        } catch (cancelled: CancellationException) {
            urlImportFlow.value = UserApiUrlImportState.Idle
            throw cancelled
        } catch (failure: Exception) {
            urlImportFlow.value = UserApiUrlImportState.Failed(failure.message ?: "Import failed")
            Result.failure(failure)
        } finally {
            importingFlow.value = false
            _uiState.value = snapshot()
        }
    }

    private fun importScriptContent(script: String, fallbackName: String, originalUrl: String? = null): Result<UserApiInfo> {
        val meta = parseUserApiScriptHeader(script, fallbackName)
        val result = userApiManager.importApi(script, meta, originalUrl)
        result.onSuccess { imported ->
            feedbackFlow.value = imported.name
            if (activeIdFlow.value == null) {
                selectSource(imported.id)
            }
        }
        return result
    }

    /**
     * Resolves a playable [MediaItem] for a song.
     * Local songs play directly; online songs strictly require a user-imported JS source, with
     * silent cross-source fallback if the primary platform fails to resolve a URL.
     */
    private val fastFallback = FastSourceFallback(maxParallel = 2, elapsedRealtime = android.os.SystemClock::elapsedRealtime)

    suspend fun resolvePlayableItem(
        song: MusicInfo,
        quality: Quality = KnownQualities._128K,
        exactQuality: Boolean = false,
        // null means a download/non-player call: preserve original serial behavior.
        fastToggleSource: Boolean? = null,
    ): WearResolveUrlResult = withContext(Dispatchers.IO) {
        if (song.isLocal) {
            val localItem = song.toPlayableMediaItem()
            return@withContext if (localItem != null) {
                WearResolveUrlResult.Resolved(localItem, song, switchedSource = false)
            } else {
                WearResolveUrlResult.Failed("Local file missing")
            }
        }

        val canonical = song.canonicalizeSodaAlias()
        val soda = isSodaSource(canonical.source)
        if (soda && !canonical.hasUsableSodaIdentity())
            return@withContext WearResolveUrlResult.Failed("Unknown Soda track identity")
        val bridge = (if (soda) userApiManager.ensureActiveSodaBridge() else ensureActiveBridgeReady())
            ?: return@withContext WearResolveUrlResult.NoCustomSource
        scheduleIdleRelease()

        val supported = bridge.declaredPlaybackQualities(canonical)
        if (soda && supported.isNullOrEmpty())
            return@withContext WearResolveUrlResult.Failed("Soda track namespace/quality not declared")
        if (exactQuality && !bridge.supportsPlaybackQuality(canonical, quality)) {
            return@withContext WearResolveUrlResult.Failed("Unsupported quality")
        }
        val candidates = if (exactQuality) listOf(quality)
            else playbackFallbackQualities(quality)
        if (fastToggleSource == true && !exactQuality) {
            val winner = try {
                fastFallback.resolve(
                    origin = canonical,
                    qualities = candidates,
                    apiId = bridge.apiInfo.id,
                    search = { findAlternativeSources(canonical, limitPerSource = 4, boundedFallbackSearch = true) },
                    resolveOrigin = { tier -> tryResolveWithBridge(bridge, canonical, listOf(tier), failOnRateLimit = true) },
                    resolveAlternate = { alt, tier ->
                        tryResolveWithBridge(bridge, alt, listOf(tier), failOnRateLimit = true)?.copy(switchedSource = true)
                    },
                )
            } catch (e: FastSourceRateLimitException) {
                return@withContext WearResolveUrlResult.Failed(e.message ?: "Source rate limited", rateLimited = true)
            }
            if (soda && !userApiManager.isActiveSodaBridge(bridge))
                return@withContext WearResolveUrlResult.Failed("Source changed")
            return@withContext winner ?: WearResolveUrlResult.Failed("Unable to resolve playable URL")
        }
        tryResolveWithBridge(bridge, canonical, candidates)?.let { return@withContext it }
        if (exactQuality) return@withContext WearResolveUrlResult.Failed("Quality unavailable")

        // Silent cross-source fallback via AggregateSearch metadata + active custom JS source.
        val alternatives = findAlternativeSources(
            canonical, limitPerSource = 4, boundedFallbackSearch = fastToggleSource != null,
        ).take(4)
        for (tier in candidates) {
            for (alt in alternatives) {
                if (soda && !userApiManager.isActiveSodaBridge(bridge))
                    return@withContext WearResolveUrlResult.Failed("Source changed")
                tryResolveWithBridge(bridge, alt, listOf(tier))?.let {
                    if (soda && !userApiManager.isActiveSodaBridge(bridge))
                        return@withContext WearResolveUrlResult.Failed("Source changed")
                    return@withContext it.copy(switchedSource = true)
                }
            }
        }

        WearResolveUrlResult.Failed("Unable to resolve playable URL")
    }

    suspend fun findAlternativeSources(
        song: MusicInfo,
        limitPerSource: Int = 6,
        boundedFallbackSearch: Boolean = false,
    ): List<MusicInfo> =
        withContext(Dispatchers.IO) {
            val canonical = song.canonicalizeSodaAlias()
            if (isSodaSource(canonical.source) && !canonical.hasUsableSodaIdentity()) return@withContext emptyList()
            val keyword = listOf(canonical.name, canonical.singer).filter { it.isNotBlank() }.joinToString(" ").trim()
            if (keyword.isEmpty()) return@withContext emptyList()
            val results = if (boundedFallbackSearch) {
                searchFallbackSources(
                    aggregateSearch.allSources.filter { it.sourceId != canonical.source },
                    keyword, limit = limitPerSource,
                )
            } else {
                try {
                    aggregateSearch.searchAll(keyword, page = 1, limit = limitPerSource)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    emptyList()
                }
            }
            currentCoroutineContext().ensureActive()
            results
                .asSequence()
                .flatMap { it.list.asSequence() }
                .filter { it.source != canonical.source }
                .map { candidate -> candidate to scoreCrossSourceMatch(canonical, candidate) }
                .filter { (_, score) -> score >= 35 }
                .sortedByDescending { (_, score) -> score }
                .distinctBy { (candidate, _) -> "${candidate.source}:${candidate.id}" }
                .map { (candidate, _) -> candidate }
                .take(12)
                .toList()
        }

    suspend fun resolveDownloadLyrics(song: MusicInfo, preferWords: Boolean): String? = withContext(Dispatchers.IO) {
        val bridge = activeIdFlow.value?.let { sourceRegistry.getSource("user_api_$it") } as? UserApiSourceBridge
        var fallback: String? = null
        val providers = if (isSodaSource(song.source)) listOfNotNull(aggregateSearch.getSource(KnownSources.SD))
            else listOfNotNull(aggregateSearch.getSource(song.source), bridge)
        for (source in providers) {
            ensureActive()
            val lyrics = try {
                source.getLyric(song).getOrNull()?.let { downloadLyrics(it, preferWords) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            } ?: continue
            if (!preferWords || lyrics.contains("[awlrc:")) return@withContext lyrics
            if (fallback == null) fallback = lyrics
        }
        fallback
    }

    suspend fun resolveArtwork(song: MusicInfo): String? = withContext(Dispatchers.IO) {
        val bridge = activeIdFlow.value?.let { sourceRegistry.getSource("user_api_$it") } as? UserApiSourceBridge
        val providers = if (isSodaSource(song.source)) listOfNotNull(aggregateSearch.getSource(KnownSources.SD))
            else listOfNotNull(aggregateSearch.getSource(song.source), bridge)
        for (source in providers) {
            ensureActive()
            val url = try {
                source.getPic(song).getOrNull()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            onlineCoverUrl(url)?.let { return@withContext it }
        }
        null
    }

    private suspend fun ensureActiveBridgeReady(): UserApiSourceBridge? {
        val activeId = activeIdFlow.value ?: userApiManager.apiList.value.firstOrNull()?.id ?: return null
        val sourceId = "user_api_$activeId"
        (sourceRegistry.getSource(sourceId) as? UserApiSourceBridge)?.let { return it }

        val apiInfo = userApiManager.apiList.value.firstOrNull { it.id == activeId } ?: return null
        activeIdFlow.value = activeId
        userApiManager.setActiveId(activeId)
        userApiManager.loadApi(apiInfo)

        withTimeoutOrNull(INIT_WAIT_MS) {
            userApiManager.status.first { status ->
                status.apiInfo?.id == activeId && (status.status || status.message != null)
            }
        }
        return sourceRegistry.getSource(sourceId) as? UserApiSourceBridge
    }

    private suspend fun tryResolveWithBridge(
        bridge: UserApiSourceBridge,
        song: MusicInfo,
        candidates: List<Quality>,
        failOnRateLimit: Boolean = false,
    ): WearResolveUrlResult.Resolved? {
        val canonical = song.canonicalizeSodaAlias()
        for (q in candidates) {
            if (isSodaSource(canonical.source) && !userApiManager.isActiveSodaBridge(bridge)) return null
            if (!bridge.supportsPlaybackQuality(canonical, q)) continue
            val url = try {
                val result = bridge.getMusicUrl(canonical, q)
                val error = result.exceptionOrNull()
                if (failOnRateLimit && error?.isSourceRateLimited() == true) throw FastSourceRateLimitException(error)
                result.getOrNull()
            } catch (e: CancellationException) {
                throw e
            } catch (e: FastSourceRateLimitException) {
                throw e
            } catch (e: Exception) {
                if (failOnRateLimit && e.isSourceRateLimited()) throw FastSourceRateLimitException(e)
                null
            }
            currentCoroutineContext().ensureActive()
            if (isSodaSource(canonical.source) && !userApiManager.isActiveSodaBridge(bridge)) return null
            if (!url.isNullOrBlank() && (url.startsWith("http://") || url.startsWith("https://"))) {
                return WearResolveUrlResult.Resolved(buildOnlineMediaItem(canonical, url), canonical, quality = q)
            }
        }
        return null
    }

    private fun scheduleIdleRelease() {
        idleReleaseJob?.cancel()
        idleReleaseJob = scope.launch {
            delay(IDLE_ENGINE_RELEASE_MS)
            val id = activeIdFlow.value ?: return@launch
            userApiManager.unloadApi(id)
            _uiState.update { it.copy(isEngineLoaded = false) }
        }
    }

    companion object {
        private const val MAX_SCRIPT_BYTES = 9 * 1024 * 1024
        private const val INIT_WAIT_MS = 6_000L
        private const val IDLE_ENGINE_RELEASE_MS = 90_000L
    }
}
