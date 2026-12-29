package cn.guoyujie666.music.compose.wear.lyrics

import android.content.Context
import android.util.LruCache
import cn.guoyujie666.music.compose.core.lyric.LrcParser
import cn.guoyujie666.music.compose.core.lyric.ParsedLyric
import cn.guoyujie666.music.compose.core.model.LyricInfo
import cn.guoyujie666.music.compose.core.model.LyricWordHighlightStyles
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.MusicInfoMetaLocal
import cn.guoyujie666.music.compose.core.music.AggregateSearch
import cn.guoyujie666.music.compose.core.music.SourceRegistry
import cn.guoyujie666.music.compose.core.userapi.UserApiSourceBridge
import cn.guoyujie666.music.compose.wear.download.downloadLyrics
import cn.guoyujie666.music.compose.wear.isLocalAudioReference
import cn.guoyujie666.music.compose.wear.localAudioUri
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class WearLyricFontSize(val mainSp: Float, val subSp: Float) {
    Small(13f, 10.5f),
    Medium(15f, 11.5f),
    Large(18f, 13f),
}

internal data class WearLyricsSettings(
    val wordHighlight: Boolean = true,
    val showTranslation: Boolean = true,
    val showRomaji: Boolean = false,
    val tapToSeek: Boolean = true,
    val fontSize: WearLyricFontSize = WearLyricFontSize.Medium,
    val highlightStyle: String = LyricWordHighlightStyles.SWEEP,
    val focusBlur: Boolean = false,
)

internal data class WearLyricSourceSearchState(
    val query: String = "",
    val isSearching: Boolean = false,
    val applyingCandidateId: String? = null,
    val candidates: List<WearLyricCandidate> = emptyList(),
    val statusMessage: String? = null,
)

internal data class WearLyricsUiState(
    val songId: String? = null,
    val parsed: ParsedLyric? = null,
    val isLoading: Boolean = false,
    val activeSourceLabel: String? = null,
    val hasCustomOverride: Boolean = false,
    val settings: WearLyricsSettings = WearLyricsSettings(),
    val sourceSearch: WearLyricSourceSearchState = WearLyricSourceSearchState(),
) {
    val isTimed: Boolean get() = parsed?.lines?.firstOrNull()?.timeMs?.let { it != Long.MAX_VALUE } == true
}

@Singleton
internal class WearLyricsController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val lrcParser: LrcParser,
    private val aggregateSearch: AggregateSearch,
    private val sourceRegistry: SourceRegistry,
    private val multiSourceEngine: WearMultiSourceLyricEngine,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cache = LruCache<String, Pair<ParsedLyric, String?>>(24)
    private val recentLyrics = RecentLyricsCache(context.cacheDir, subDir = "recent-lyrics", maxEntries = 24)
    private val overrideLyrics = RecentLyricsCache(context.filesDir, subDir = "lyric-overrides", maxEntries = 64)
    private val prefs = context.getSharedPreferences("wear_lyrics", Context.MODE_PRIVATE)
    private val _uiState = MutableStateFlow(
        WearLyricsUiState(
            settings = WearLyricsSettings(
                wordHighlight = prefs.getBoolean("wordHighlight", true),
                highlightStyle = if (prefs.getString("style", null) == LyricWordHighlightStyles.FADE) {
                    LyricWordHighlightStyles.FADE
                } else LyricWordHighlightStyles.SWEEP,
                focusBlur = prefs.getBoolean("focusBlur", true),
                showTranslation = prefs.getBoolean("translation", true),
                showRomaji = prefs.getBoolean("romaji", false),
                tapToSeek = prefs.getBoolean("tapToSeek", true),
                fontSize = WearLyricFontSize.entries.firstOrNull { it.name == prefs.getString("fontSize", null) }
                    ?: WearLyricFontSize.Medium,
            ),
        ),
    )
    val uiState: StateFlow<WearLyricsUiState> = _uiState.asStateFlow()

    private var fetchJob: Job? = null
    private var sourceSearchJob: Job? = null
    private var activeSong: MusicInfo? = null

    private fun songKey(song: MusicInfo): String = "${song.source}:${song.id}"

    private fun overrideLabelKey(key: String): String = "override_label:$key"

    fun loadForSong(song: MusicInfo?) {
        activeSong = song
        if (song == null) {
            fetchJob?.cancel()
            sourceSearchJob?.cancel()
            _uiState.update {
                it.copy(
                    songId = null,
                    parsed = null,
                    isLoading = false,
                    activeSourceLabel = null,
                    hasCustomOverride = false,
                    sourceSearch = WearLyricSourceSearchState(),
                )
            }
            return
        }
        val cacheKey = songKey(song)
        if (_uiState.value.songId == cacheKey && (_uiState.value.parsed != null || _uiState.value.isLoading)) {
            return
        }
        fetchJob?.cancel()
        sourceSearchJob?.cancel()
        val hasOverride = prefs.contains(overrideLabelKey(cacheKey))
        cache.get(cacheKey)?.let { (cached, label) ->
            _uiState.update {
                it.copy(
                    songId = cacheKey,
                    parsed = cached,
                    isLoading = false,
                    activeSourceLabel = label,
                    hasCustomOverride = hasOverride,
                    sourceSearch = WearLyricSourceSearchState(),
                )
            }
            return
        }

        _uiState.update {
            it.copy(
                songId = cacheKey,
                parsed = null,
                isLoading = true,
                activeSourceLabel = prefs.getString(overrideLabelKey(cacheKey), null),
                hasCustomOverride = hasOverride,
                sourceSearch = WearLyricSourceSearchState(),
            )
        }
        fetchJob = scope.launch {
            val savedOverride = overrideLyrics.read(cacheKey)
            val savedRecent = if (savedOverride != null || song.isLocal) null else recentLyrics.read(cacheKey)
            val savedInfo = savedOverride ?: savedRecent
            val savedParsed = savedInfo?.let { info ->
                runCatching { lrcParser.fromLyricInfo(info) }.getOrNull()?.takeIf { it.lines.isNotEmpty() }
            }
            ensureActive()
            if (savedParsed != null) {
                val savedLabel = if (savedOverride != null) prefs.getString(overrideLabelKey(cacheKey), null) else null
                _uiState.update {
                    if (it.songId == cacheKey) {
                        it.copy(
                            parsed = savedParsed,
                            isLoading = false,
                            activeSourceLabel = savedLabel ?: it.activeSourceLabel,
                            hasCustomOverride = savedOverride != null,
                        )
                    } else it
                }
                if (savedOverride != null) {
                    cache.put(cacheKey, savedParsed to savedLabel)
                    return@launch
                }
            }

            val resolved = try {
                fetchParsedLyric(song)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            ensureActive()
            val parsed = resolved?.first?.takeIf { it.lines.isNotEmpty() } ?: savedParsed
            val label = resolved?.second
            if (parsed != null) cache.put(cacheKey, parsed to label)
            _uiState.update { cur ->
                if (cur.songId != cacheKey) cur
                else cur.copy(
                    parsed = parsed,
                    isLoading = false,
                    activeSourceLabel = label ?: cur.activeSourceLabel,
                    hasCustomOverride = prefs.contains(overrideLabelKey(cacheKey)),
                )
            }
        }
    }

    fun searchLyricSources(
        title: String,
        artist: String,
        durationMs: Long = 0L,
        customKeyword: String? = null,
    ) {
        val keyword = customKeyword?.trim()?.takeIf { it.isNotEmpty() }
            ?: listOf(title, artist).filter { it.isNotBlank() }.joinToString(" ").trim()
        if (keyword.isEmpty()) return

        sourceSearchJob?.cancel()
        _uiState.update {
            it.copy(
                sourceSearch = it.sourceSearch.copy(
                    query = keyword,
                    isSearching = true,
                    statusMessage = null,
                ),
            )
        }
        sourceSearchJob = scope.launch {
            val results = try {
                multiSourceEngine.searchCandidates(
                    keyword = keyword,
                    referenceTitle = title,
                    referenceArtist = artist,
                    durationMs = durationMs,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
            ensureActive()
            _uiState.update {
                it.copy(
                    sourceSearch = it.sourceSearch.copy(
                        isSearching = false,
                        candidates = results,
                        statusMessage = if (results.isEmpty()) "未找到匹配的歌词候选" else null,
                    ),
                )
            }
        }
    }

    fun applyLyricCandidate(song: MusicInfo?, candidate: WearLyricCandidate, onApplied: () -> Unit = {}) {
        val targetSong = song ?: activeSong ?: return
        val cacheKey = songKey(targetSong)
        sourceSearchJob?.cancel()
        _uiState.update {
            it.copy(
                sourceSearch = it.sourceSearch.copy(
                    applyingCandidateId = candidate.id,
                    statusMessage = null,
                ),
            )
        }
        sourceSearchJob = scope.launch {
            val info = try {
                multiSourceEngine.fetchLyricInfo(candidate)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            ensureActive()
            val parsed = info?.takeIf { it.lyric.isNotBlank() }?.let {
                runCatching { lrcParser.fromLyricInfo(it) }.getOrNull()?.takeIf { p -> p.lines.isNotEmpty() }
            }
            if (info == null || parsed == null) {
                _uiState.update {
                    it.copy(
                        sourceSearch = it.sourceSearch.copy(
                            applyingCandidateId = null,
                            statusMessage = "该来源暂无可用歌词",
                        ),
                    )
                }
                return@launch
            }
            val label = candidate.provider.displayName
            overrideLyrics.write(cacheKey, info)
            recentLyrics.write(cacheKey, info)
            prefs.edit().putString(overrideLabelKey(cacheKey), label).apply()
            cache.put(cacheKey, parsed to label)
            _uiState.update { cur ->
                val updated = cur.copy(
                    sourceSearch = cur.sourceSearch.copy(
                        applyingCandidateId = null,
                        statusMessage = "已切换为 $label",
                    ),
                )
                if (cur.songId == cacheKey) {
                    updated.copy(
                        parsed = parsed,
                        isLoading = false,
                        activeSourceLabel = label,
                        hasCustomOverride = true,
                    )
                } else updated
            }
            withContext(Dispatchers.Main) { onApplied() }
        }
    }

    fun resetLyricSource(song: MusicInfo?) {
        val targetSong = song ?: activeSong ?: return
        val cacheKey = songKey(targetSong)
        overrideLyrics.delete(cacheKey)
        prefs.edit().remove(overrideLabelKey(cacheKey)).apply()
        cache.remove(cacheKey)
        _uiState.update {
            if (it.songId == cacheKey) {
                it.copy(parsed = null, isLoading = false, activeSourceLabel = null, hasCustomOverride = false)
            } else it
        }
        loadForSong(targetSong)
    }

    fun updateSettings(transform: (WearLyricsSettings) -> WearLyricsSettings) {
        val settings = transform(_uiState.value.settings)
        _uiState.update { it.copy(settings = settings) }
        prefs.edit()
            .putBoolean("wordHighlight", settings.wordHighlight)
            .putString("style", settings.highlightStyle)
            .putBoolean("focusBlur", settings.focusBlur)
            .putBoolean("translation", settings.showTranslation)
            .putBoolean("romaji", settings.showRomaji)
            .putBoolean("tapToSeek", settings.tapToSeek)
            .putString("fontSize", settings.fontSize.name)
            .apply()
    }

    /**
     * Unified download lyric resolver: shares the exact same per-song override, built-in source,
     * and Lyrico multi-source engine as live playback.
     */
    suspend fun resolveDownloadLyrics(song: MusicInfo, preferWords: Boolean): String? = withContext(Dispatchers.IO) {
        val (info, _) = resolveOnlineLyricInfo(song) ?: return@withContext null
        downloadLyrics(info, preferWords)
    }

    private suspend fun fetchParsedLyric(song: MusicInfo): Pair<ParsedLyric, String?>? {
        val cacheKey = songKey(song)
        // 0. Per-song user override always wins (works for both online & local tracks).
        overrideLyrics.read(cacheKey)?.let { overrideInfo ->
            val parsed = runCatching { lrcParser.fromLyricInfo(overrideInfo) }.getOrNull()
            if (parsed != null && parsed.lines.isNotEmpty()) {
                return parsed to prefs.getString(overrideLabelKey(cacheKey), null)
            }
        }

        // 1. Local track: sidecar lyric file first, then embedded audio tags.
        if (song.isLocal) {
            val path = (song.meta as? MusicInfoMetaLocal)?.filePath?.takeIf(::isLocalAudioReference) ?: return null
            val uri = localAudioUri(path)
            if (uri.scheme == "file") {
                val audioFile = File(uri.path ?: return null)
                for (ext in LrcParser.SUPPORTED_LYRIC_EXTENSIONS) {
                    val sidecar = File(audioFile.parentFile, "${audioFile.nameWithoutExtension}.$ext")
                    val raw = runCatching {
                        if (sidecar.isFile && sidecar.length() in 1L..MAX_LYRIC_BYTES.toLong()) sidecar.readText() else null
                    }.getOrNull()
                    if (!raw.isNullOrBlank()) {
                        parseLocalLyrics(lrcParser, raw)?.let { return it to null }
                    }
                }
            }
            val lyrics = context.contentResolver.openInputStream(uri)?.use(::readEmbeddedLyrics) ?: return null
            return parseLocalLyrics(lrcParser, lyrics)?.let { it to null }
        }

        // 2. Unified online resolution (built-in -> custom JS bridge -> Lyrico multi-source enrichment).
        val (info, label) = resolveOnlineLyricInfo(song) ?: return null
        val parsed = runCatching { lrcParser.fromLyricInfo(info) }.getOrNull()?.takeIf { it.lines.isNotEmpty() }
            ?: return null
        recentLyrics.write(cacheKey, info)
        return parsed to label
    }

    /**
     * Single source of truth for resolving online lyrics for both playback & download:
     * 1) User-pinned lyric override (if selected in "More Options -> Switch Lyric Source")
     * 2) Built-in platform lyric / custom JS bridge
     * 3) Smart Lyrico multi-source auto-enrichment when lyrics are missing or foreign-without-translation
     */
    private suspend fun resolveOnlineLyricInfo(song: MusicInfo): Pair<LyricInfo, String?>? {
        currentCoroutineContext().ensureActive()
        val cacheKey = songKey(song)

        overrideLyrics.read(cacheKey)?.takeIf { it.lyric.isNotBlank() }?.let { overrideInfo ->
            return overrideInfo to prefs.getString(overrideLabelKey(cacheKey), null)
        }

        var primary: LyricInfo? = null
        val builtIn = aggregateSearch.getSource(song.source)
        val builtInLyric = try {
            builtIn?.getLyric(song)?.getOrNull()?.takeIf { it.lyric.isNotBlank() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (builtInLyric != null) {
            primary = builtInLyric
        } else {
            val userBridge = sourceRegistry.getAllSources().firstOrNull { it is UserApiSourceBridge }
            primary = try {
                userBridge?.getLyric(song)?.getOrNull()?.takeIf { it.lyric.isNotBlank() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }

        currentCoroutineContext().ensureActive()
        if (primary == null) {
            val auto = multiSourceEngine.autoResolveBest(song, requireTranslation = false)
            if (auto != null) {
                recentLyrics.write(cacheKey, auto.first)
                return auto.first to auto.second.displayName
            }
            return null
        }

        // If primary lyrics are foreign-language (e.g. English/Japanese/Korean) and lack Chinese translation,
        // automatically try enriching from Netease/QQ with high-confidence matching.
        val needsTranslation = primary.tlyric.isNullOrBlank() &&
            WearLyricProcessor.isPredominantlyForeign(primary.lyric)
        if (needsTranslation) {
            val enriched = multiSourceEngine.autoResolveBest(song, requireTranslation = true)
            if (enriched != null && !enriched.first.tlyric.isNullOrBlank()) {
                val merged = if (enriched.first.lxlyric.isNullOrBlank() && !primary.lxlyric.isNullOrBlank()) {
                    enriched.first.copy(lxlyric = primary.lxlyric)
                } else {
                    enriched.first
                }
                recentLyrics.write(cacheKey, merged)
                return merged to enriched.second.displayName
            }
        }

        return primary to null
    }
}
