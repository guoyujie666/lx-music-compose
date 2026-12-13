package cn.guoyujie666.music.compose.wear.lyrics

import android.content.Context
import android.util.LruCache
import cn.guoyujie666.music.compose.core.lyric.LrcParser
import cn.guoyujie666.music.compose.core.lyric.ParsedLyric
import cn.guoyujie666.music.compose.core.model.LyricWordHighlightStyles
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.MusicInfoMetaLocal
import cn.guoyujie666.music.compose.core.music.AggregateSearch
import cn.guoyujie666.music.compose.core.music.SourceRegistry
import cn.guoyujie666.music.compose.core.userapi.UserApiSourceBridge
import cn.guoyujie666.music.compose.wear.isLocalAudioReference
import cn.guoyujie666.music.compose.wear.localAudioUri
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal enum class WearLyricFontSize(val mainSp: Float, val subSp: Float) {
    Small(13f, 10.5f),
    Medium(15f, 11.5f),
    Large(18f, 13f),
}

internal data class WearLyricsSettings(
    val wordHighlight: Boolean = false,
    val showTranslation: Boolean = true,
    val showRomaji: Boolean = false,
    val tapToSeek: Boolean = true,
    val fontSize: WearLyricFontSize = WearLyricFontSize.Medium,
    val highlightStyle: String = LyricWordHighlightStyles.FADE,
    val glow: Boolean = true,
    val focusBlur: Boolean = true,
)

internal data class WearLyricsUiState(
    val songId: String? = null,
    val parsed: ParsedLyric? = null,
    val isLoading: Boolean = false,
    val settings: WearLyricsSettings = WearLyricsSettings(),
) {
    val isTimed: Boolean get() = parsed?.lines?.firstOrNull()?.timeMs?.let { it != Long.MAX_VALUE } == true
}

@Singleton
internal class WearLyricsController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val lrcParser: LrcParser,
    private val aggregateSearch: AggregateSearch,
    private val sourceRegistry: SourceRegistry,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cache = LruCache<String, ParsedLyric>(16)
    private val prefs = context.getSharedPreferences("wear_lyrics", Context.MODE_PRIVATE)
    private val _uiState = MutableStateFlow(WearLyricsUiState(settings = WearLyricsSettings(
        wordHighlight = prefs.getBoolean("wordHighlight", false),
        highlightStyle = if (prefs.getString("style", null) == LyricWordHighlightStyles.SWEEP) {
            LyricWordHighlightStyles.SWEEP
        } else LyricWordHighlightStyles.FADE,
        glow = prefs.getBoolean("glow", true),
        focusBlur = prefs.getBoolean("focusBlur", true),
        showTranslation = prefs.getBoolean("translation", true),
        showRomaji = prefs.getBoolean("romaji", false),
        tapToSeek = prefs.getBoolean("tapToSeek", true),
        fontSize = WearLyricFontSize.entries.firstOrNull { it.name == prefs.getString("fontSize", null) }
            ?: WearLyricFontSize.Medium,
    )))
    val uiState: StateFlow<WearLyricsUiState> = _uiState.asStateFlow()

    private var fetchJob: Job? = null

    fun loadForSong(song: MusicInfo?) {
        if (song == null) {
            fetchJob?.cancel()
            _uiState.update { it.copy(songId = null, parsed = null, isLoading = false) }
            return
        }
        val cacheKey = "${song.source}:${song.id}"
        if (_uiState.value.songId == cacheKey && (_uiState.value.parsed != null || _uiState.value.isLoading)) {
            return
        }
        fetchJob?.cancel()
        cache.get(cacheKey)?.let { cached ->
            _uiState.update { it.copy(songId = cacheKey, parsed = cached, isLoading = false) }
            return
        }

        _uiState.update { it.copy(songId = cacheKey, parsed = null, isLoading = true) }
        fetchJob = scope.launch {
            val parsed = try {
                fetchParsedLyric(song)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            ensureActive()
            if (parsed != null && parsed.lines.isNotEmpty()) {
                cache.put(cacheKey, parsed)
            }
            _uiState.update { cur ->
                if (cur.songId != cacheKey) cur
                else cur.copy(parsed = parsed, isLoading = false)
            }
        }
    }

    fun updateSettings(transform: (WearLyricsSettings) -> WearLyricsSettings) {
        val settings = transform(_uiState.value.settings)
        _uiState.update { it.copy(settings = settings) }
        prefs.edit()
            .putBoolean("wordHighlight", settings.wordHighlight)
            .putString("style", settings.highlightStyle)
            .putBoolean("glow", settings.glow)
            .putBoolean("focusBlur", settings.focusBlur)
            .putBoolean("translation", settings.showTranslation)
            .putBoolean("romaji", settings.showRomaji)
            .putBoolean("tapToSeek", settings.tapToSeek)
            .putString("fontSize", settings.fontSize.name)
            .apply()
    }

    private suspend fun fetchParsedLyric(song: MusicInfo): ParsedLyric? {
        // 1. Preserve the sidecar preference, then inspect the audio's own metadata.
        if (song.isLocal) {
            val path = (song.meta as? MusicInfoMetaLocal)?.filePath?.takeIf(::isLocalAudioReference) ?: return null
            val uri = localAudioUri(path)
            if (uri.scheme == "file") {
                val audioFile = File(uri.path ?: return null)
                val sidecar = File(audioFile.parentFile, "${audioFile.nameWithoutExtension}.lrc")
                val raw = runCatching {
                    if (sidecar.isFile && sidecar.length() in 1L..MAX_LYRIC_BYTES.toLong()) sidecar.readText() else null
                }.getOrNull()
                if (!raw.isNullOrBlank()) {
                    parseLocalLyrics(lrcParser, raw)?.let { return it }
                }
            }
            val lyrics = context.contentResolver.openInputStream(uri)?.use(::readEmbeddedLyrics) ?: return null
            return parseLocalLyrics(lrcParser, lyrics)
        }

        // 2. Built-in metadata source lyric
        val builtIn = aggregateSearch.getSource(song.source)
        val builtInLyric = runCatching { builtIn?.getLyric(song)?.getOrNull() }.getOrNull()
        if (builtInLyric != null && builtInLyric.lyric.isNotBlank()) {
            return lrcParser.parse(builtInLyric.lyric, builtInLyric.tlyric, builtInLyric.rlyric, builtInLyric.lxlyric)
        }

        // 3. Fallback to active custom JS source bridge if loaded
        val userBridge = sourceRegistry.getAllSources().firstOrNull { it is UserApiSourceBridge }
        val userLyric = runCatching { userBridge?.getLyric(song)?.getOrNull() }.getOrNull()
        if (userLyric != null && userLyric.lyric.isNotBlank()) {
            return lrcParser.parse(userLyric.lyric, userLyric.tlyric, userLyric.rlyric, userLyric.lxlyric)
        }

        return null
    }
}
