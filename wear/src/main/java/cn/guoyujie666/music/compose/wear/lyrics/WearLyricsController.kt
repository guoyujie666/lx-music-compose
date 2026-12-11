package cn.guoyujie666.music.compose.wear.lyrics

import android.util.LruCache
import cn.guoyujie666.music.compose.core.lyric.LrcParser
import cn.guoyujie666.music.compose.core.lyric.ParsedLyric
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.MusicInfoMetaLocal
import cn.guoyujie666.music.compose.core.music.AggregateSearch
import cn.guoyujie666.music.compose.core.music.SourceRegistry
import cn.guoyujie666.music.compose.core.userapi.UserApiSourceBridge
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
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
)

internal data class WearLyricsUiState(
    val songId: String? = null,
    val parsed: ParsedLyric? = null,
    val isLoading: Boolean = false,
    val settings: WearLyricsSettings = WearLyricsSettings(),
)

@Singleton
internal class WearLyricsController @Inject constructor(
    private val lrcParser: LrcParser,
    private val aggregateSearch: AggregateSearch,
    private val sourceRegistry: SourceRegistry,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cache = LruCache<String, ParsedLyric>(16)
    private val _uiState = MutableStateFlow(WearLyricsUiState())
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
        cache.get(cacheKey)?.let { cached ->
            _uiState.update { it.copy(songId = cacheKey, parsed = cached, isLoading = false) }
            return
        }

        fetchJob?.cancel()
        _uiState.update { it.copy(songId = cacheKey, parsed = null, isLoading = true) }
        fetchJob = scope.launch {
            val parsed = fetchParsedLyric(song)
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
        _uiState.update { it.copy(settings = transform(it.settings)) }
    }

    private suspend fun fetchParsedLyric(song: MusicInfo): ParsedLyric? {
        // 1. Local sidecar .lrc file if song is a file-backed local track
        if (song.isLocal) {
            val localMeta = song.meta as? MusicInfoMetaLocal
            val path = localMeta?.filePath.orEmpty()
            if (path.startsWith("/") || path.startsWith("file://")) {
                val audioFile = File(path.removePrefix("file://"))
                val lrcFile = File(audioFile.parentFile, "${audioFile.nameWithoutExtension}.lrc")
                if (lrcFile.exists() && lrcFile.isFile) {
                    val raw = runCatching { lrcFile.readText(Charsets.UTF_8) }.getOrNull()
                    if (!raw.isNullOrBlank()) {
                        val info = lrcParser.parseFileContent(raw)
                        return lrcParser.parse(info.lyric, info.tlyric, info.rlyric, info.lxlyric)
                    }
                }
            }
            return null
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
