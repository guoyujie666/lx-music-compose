package cn.guoyujie666.music.compose.core.player

import android.content.Context
import cn.guoyujie666.music.compose.core.event.EventBus
import dagger.hilt.android.qualifiers.ApplicationContext
import cn.guoyujie666.music.compose.core.lyric.LyricLine
import cn.guoyujie666.music.compose.core.model.LyricInfo
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.KnownSources
import cn.guoyujie666.music.compose.core.model.isSodaSource
import cn.guoyujie666.music.compose.core.model.canonicalizeSodaAlias
import cn.guoyujie666.music.compose.core.model.canonicalizeSodaList
import cn.guoyujie666.music.compose.core.model.hasUsableSodaIdentity
import cn.guoyujie666.music.compose.core.userapi.UserApiSourceBridge
import cn.guoyujie666.music.compose.core.model.Quality
import cn.guoyujie666.music.compose.core.model.MusicToggleModes
import cn.guoyujie666.music.compose.core.model.PlayInfo
import cn.guoyujie666.music.compose.core.model.PlayMusicInfo
import cn.guoyujie666.music.compose.core.model.PlaybackProgress
import cn.guoyujie666.music.compose.core.model.PlayerStatus
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.Toast
import cn.guoyujie666.music.compose.core.music.AggregateSearch
import cn.guoyujie666.music.compose.core.music.MusicSource
import cn.guoyujie666.music.compose.core.music.SourceRegistry
import cn.guoyujie666.music.compose.core.music.UserApiSource
import cn.guoyujie666.music.compose.core.music.searchFallbackSources
import cn.guoyujie666.music.compose.core.setting.SettingsManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import android.util.Log
import androidx.annotation.MainThread
import cn.guoyujie666.music.compose.core.model.AppSetting
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

// Leave a short margin before PlaybackPreparationLock's OS-enforced 120s timeout.
private const val PREPARATION_RESOLVE_TIMEOUT_MS = 110_000L

/**
 * Core player controller — orchestrates music playback.
 *
 * Ported from src/core/player/player.ts and src/plugins/player/.
 * Replaces react-native-track-player with Media3 ExoPlayer.
 *
 * Key design decisions:
 * - State managed via MutableStateFlow (replaces mutable singleton + events)
 * - The controller owns queue navigation; Media3 holds only the current song
 * - Cross-source matching and dislike filtering preserved
 */
@Singleton
class PlayerController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val eventBus: EventBus,
    private val settingsManager: SettingsManager,
    private val exoPlayerManager: ExoPlayerManager,
    private val aggregateSearch: AggregateSearch,
    private val sourceRegistry: SourceRegistry,
    private val lrcParser: cn.guoyujie666.music.compose.core.lyric.LrcParser
) {
    private fun showError(msg: String) {
        Handler(Looper.getMainLooper()).post { Toast.makeText(context, msg, Toast.LENGTH_LONG).show() }
    }

    private fun updateNotification(title: String, artist: String, albumArtUrl: String?) {
        try {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
            val baseBuilder = androidx.core.app.NotificationCompat.Builder(context, "lx_music_playback")
                .setContentTitle(title.ifEmpty { "LX Music" })
                .setContentText(artist.ifEmpty { "Playing..." })
                .setSmallIcon(context.applicationInfo.icon)
                .setOngoing(true)
                .setPriority(androidx.core.app.NotificationCompat.PRIORITY_LOW)
            // Post immediately with title/artist
            nm.notify(1, baseBuilder.build())
            // Download and apply cover in background
            if (albumArtUrl != null) {
                Thread {
                    try {
                        val url = java.net.URL(albumArtUrl)
                        val conn = url.openConnection() as java.net.HttpURLConnection
                        conn.connectTimeout = 10000; conn.readTimeout = 10000
                        conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; WOW64) AppleWebKit/537.36")
                        conn.instanceFollowRedirects = true
                        val bitmap = android.graphics.BitmapFactory.decodeStream(conn.inputStream)
                        conn.disconnect()
                        if (bitmap != null) {
                            val builder = androidx.core.app.NotificationCompat.Builder(context, "lx_music_playback")
                                .setContentTitle(title.ifEmpty { "LX Music" })
                                .setContentText(artist.ifEmpty { "Playing..." })
                                .setSmallIcon(context.applicationInfo.icon)
                                .setLargeIcon(bitmap)
                                .setOngoing(true)
                                .setPriority(androidx.core.app.NotificationCompat.PRIORITY_LOW)
                            nm.notify(1, builder.build())
                        }
                    } catch (_: Exception) {}
                }.start()
            }
        } catch (_: Exception) {}
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    // === Player Status ===
    private val _status = MutableStateFlow(PlayerStatus())
    val status: StateFlow<PlayerStatus> = _status.asStateFlow()

    // === Playback State ===
    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()
    val isLoading: StateFlow<Boolean> = observePlaybackLoading(
        scope, isPlaying, exoPlayerManager.preparingPlayback, exoPlayerManager.bufferingPlayback,
    )

    private val _currentMusicInfo = MutableStateFlow<PlayMusicInfo?>(null)
    val currentMusicInfo: StateFlow<PlayMusicInfo?> = _currentMusicInfo.asStateFlow()

    private val _playInfo = MutableStateFlow(PlayInfo())
    val playInfo: StateFlow<PlayInfo> = _playInfo.asStateFlow()

    private val _progress = MutableStateFlow(PlaybackProgress())
    val progress: StateFlow<PlaybackProgress> = _progress.asStateFlow()

    private val _volume = MutableStateFlow(1f)
    val volume: StateFlow<Float> = _volume.asStateFlow()

    private val _playbackRate = MutableStateFlow(1f)
    val playbackRate: StateFlow<Float> = _playbackRate.asStateFlow()

    // === Lyric & Cover ===
    private val _lyricLines = MutableStateFlow<List<LyricLine>>(emptyList())
    val lyricLines: StateFlow<List<LyricLine>> = _lyricLines.asStateFlow()

    // External lyric consumers need request identity alongside the parsed text.
    // A new queue entry and the old retained Media3 item can coexist while resolving.
    private val _playbackLyricDocument = MutableStateFlow<PlaybackLyricDocument?>(null)
    val playbackLyricDocument: StateFlow<PlaybackLyricDocument?> = _playbackLyricDocument.asStateFlow()

    private val _albumArt = MutableStateFlow<String?>(null)
    val albumArt: StateFlow<String?> = _albumArt.asStateFlow()

    private val commentPager = cn.guoyujie666.music.compose.core.music.CommentPager(scope, sourceFor = { music ->
        // Comments belong to the song's native platform, independently of its playback URL provider.
        sourceRegistry.getSource(music.source)?.takeIf { it !is UserApiSource && it.supportsComments }
            ?: aggregateSearch.getSource(music.source)?.takeIf { it.supportsComments }
    })
    val comments = commentPager.state

    fun fetchComments() {
        commentPager.select(_currentMusicInfo.value?.musicInfo)
        commentPager.refresh()
    }

    fun loadMoreComments(sort: cn.guoyujie666.music.compose.core.music.CommentSort) = commentPager.loadMore(sort)
    fun retryComments(sort: cn.guoyujie666.music.compose.core.music.CommentSort) = commentPager.retry(sort)

    // === Lists ===
    private val playedList = mutableListOf<PlayMusicInfo>()          // History
    private var playedListIndex = -1
    // Each placement gets its own key. A song ID is not a queue item ID.
    private var nextQueueKey = 1L
    private var regularEntries = emptyList<PlaybackQueueEntry>()
    private var laterEntries = emptyList<PlaybackQueueEntry>()
    private var currentEntry: PlaybackQueueEntry? = null
    private var detachedDefaultQueue = false
    private val _playbackQueue = MutableStateFlow(PlaybackQueueSnapshot())
    val playbackQueue = _playbackQueue.asStateFlow()
    private fun publishQueue() {
        _playbackQueue.value = PlaybackQueueSnapshot(laterEntries, regularEntries, currentEntry)
    }
    private fun newEntry(song: MusicInfo, origin: String) = PlaybackQueueEntry(nextQueueKey++, song.canonicalizeSodaAlias(), origin)
    private fun replaceRegular(songs: List<MusicInfo>) {
        regularEntries = songs.map { newEntry(it, listId.orEmpty()) }
    }
    private val defaultList = mutableListOf<MusicInfo>()             // 试听列表 — accumulates tapped songs
    private var listId: String? = null                               // Current playlist
    // Transport navigation reads the exact same immutable sequence as the UI.
    private val musicList: List<MusicInfo>
        get() {
            val snapshot = regularEntries
            return object : AbstractList<MusicInfo>() {
                override val size get() = snapshot.size
                override fun get(index: Int) = snapshot[index].song
            }
        }
    private var randomNextMusicInfo: MusicInfo? = null               // Pre-cached random next

    // === Settings-derived state ===
    private val _togglePlayMethod = MutableStateFlow(MusicToggleModes.LIST_LOOP)
    val togglePlayMethod: StateFlow<String> = _togglePlayMethod.asStateFlow()

    fun cyclePlayMode() {
        _togglePlayMethod.value = MusicToggleModes.next(_togglePlayMethod.value)
        scope.launch {
            settingsManager.transformSettings { copy(togglePlayMethod = _togglePlayMethod.value) }
        }
    }
    private var isSavePlayTime: Boolean = false
    private var isAutoCleanPlayedList: Boolean = false
    var bluetoothLyricEnabled: Boolean = false
    private var lastBluetoothTitle: String = ""
    // === Progress tracking ===
    private var progressJob: Job? = null
    private var playbackJob: Job? = null
    private var lyricJob: Job? = null
    private var restoredMetadataJob: Job? = null
    private var playbackRequestId = 0L
    private val qualityPrefs = context.getSharedPreferences("lx_song_qualities", Context.MODE_PRIVATE)
    private val _currentQuality = MutableStateFlow<Quality?>(null)
    val currentQuality = _currentQuality.asStateFlow()
    private data class Stream(val url: String, val quality: Quality, val song: MusicInfo)
    private var activeStream: Stream? = null
    private var pendingStream: Stream? = null
    private var initialStreamReady = false
    private var qualityRecoveryJob: Job? = null
    private val failedStreamUrls = mutableSetOf<String>()
    // A completion can already be queued when a pause/replay invalidates the same loaded request.
    private var playbackControlGeneration = 0L
    private var playWhenReady = false
    private val sleepTimerEngine = SleepTimer(
        scope = scope,
        elapsedRealtime = SystemClock::elapsedRealtime,
        playingRequest = {
            playbackRequestId.takeIf {
                playWhenReady && _isPlaying.value && exoPlayerManager.currentRequestId == it
            }
        },
        stopPlayback = ::pause,
    )
    val sleepTimer: StateFlow<SleepTimerState> = sleepTimerEngine.state
    val sleepTimerPreferences: StateFlow<SleepTimerPreferences>
    // Auto-skip timer for unplayable songs (matches RN's delayNextTimeout = 5000ms)
    private var autoSkipJob: Job? = null
    private var autoSkipRequestId: Long? = null

    // Play state persistence — mirrors RN's SavedPlayInfo + initPlayInfo flow
    private val playStatePrefs = context.getSharedPreferences("lx_play_state", android.content.Context.MODE_PRIVATE)

    init {
        // Load settings synchronously so play mode is ready before any playback
        val settings = runCatching { kotlinx.coroutines.runBlocking { settingsManager.getSettings() } }.getOrDefault(AppSetting())
        sleepTimerPreferences = settingsManager.settingsFlow
            .map(::sleepTimerPreferencesFrom)
            .stateIn(scope, SharingStarted.Eagerly, sleepTimerPreferencesFrom(settings))
        _togglePlayMethod.value = settings.togglePlayMethod
        isSavePlayTime = settings.isSavePlayTime
        isAutoCleanPlayedList = settings.isAutoCleanPlayedList
        bluetoothLyricEnabled = settings.isShowBluetoothLyric
        _volume.value = settings.volume
        _playbackRate.value = settings.playbackRate
        exoPlayerManager.setAudioOffloadEnabled(settings.isEnableAudioOffload)

        scope.launch {
            sleepTimer
                .map { it is SleepTimerState.CountingDown }
                .distinctUntilChanged()
                .collect(exoPlayerManager::setSleepTimerCountingDown)
        }
        scope.launch {
            settingsManager.settingsFlow
                .map { it.isEnableAudioOffload }
                .distinctUntilChanged()
                .collect { exoPlayerManager.setAudioOffloadEnabled(it) }
        }
        scope.launch {
            settingsManager.settingsFlow
                .map { it.isSavePlayTime }
                .distinctUntilChanged()
                .collect { enabled ->
                    if (isSavePlayTime != enabled) {
                        isSavePlayTime = enabled
                        // Apply changes to this session, including clearing the saved time on disable.
                        savePlayState(force = true, capturePosition = true)
                    }
                }
        }

        scope.launch {
            // Always restore saved play state on startup (sets the song in UI)
            loadDefaultList()
            restorePlayState()
            _currentMusicInfo.value?.let { current ->
                currentEntry = regularEntries.getOrNull(_playInfo.value.playerPlayIndex)
                    ?.takeIf { !current.isTempPlay && sameMusic(it.song, current.musicInfo) }
                    ?: newEntry(current.musicInfo, current.listId)
            }
            publishQueue()

            if (_currentMusicInfo.value != null) {
                // Restore UI state (lyrics + pic) without auto-playing
                if (settings.startupAutoPlay) {
                    play()
                } else {
                    // Fetch lyrics and album art to restore full UI state
                    val restored = _currentMusicInfo.value?.musicInfo
                    restored?.let { startTrackLyrics(it, playbackRequestId) }
                    restoredMetadataJob = launch(Dispatchers.IO) {
                        val info = restored ?: return@launch
                        val src = sourceRegistry.getSource(info.source) ?: aggregateSearch.getSource(info.source)
                        try {
                            val pic = src?.getPic(info)?.getOrNull()
                            withContext(Dispatchers.Main) {
                                if (playbackRequestId == 0L && _currentMusicInfo.value?.musicInfo == info) {
                                    if (!pic.isNullOrEmpty()) _albumArt.value = pic
                                }
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {}
                    }
                }
            }
        }
        exoPlayerManager.onCompletion = completion@{ requestId ->
            if (requestId != playbackRequestId || requestId != exoPlayerManager.currentRequestId || !playWhenReady)
                return@completion
            if (sleepTimerEngine.shouldStopAtTrackEnd(requestId)) {
                pause()
                return@completion
            }
            // Acquire before posting queue navigation: STATE_ENDED has just dropped
            // ExoPlayer's wake lock and could otherwise suspend this continuation.
            exoPlayerManager.beginPreparingPlayback(requestId)
            val controlGeneration = playbackControlGeneration
            scope.launch {
                if (requestId != playbackRequestId || requestId != exoPlayerManager.currentRequestId ||
                    controlGeneration != playbackControlGeneration || !playWhenReady
                ) return@launch
                if (sleepTimerEngine.shouldStopAtTrackEnd(requestId)) pause() else playNext(isAuto = true)
            }
        }
        exoPlayerManager.onPlaybackPaused = { requestId ->
            if (requestId == playbackRequestId && playWhenReady) {
                // A permanent audio-focus loss can pause ExoPlayer without a controller command.
                pausePlayback(pausePlayer = false)
            }
        }
        exoPlayerManager.onStreamReady = { requestId ->
            if (requestId == playbackRequestId) {
                initialStreamReady = true
                val song = _currentMusicInfo.value?.musicInfo
                val change = pendingStream
                if (change != null && song != null) {
                    pendingStream = null
                    activeStream = change
                    _currentQuality.value = change.quality
                    qualityPrefs.edit().putString(song.id, change.quality).apply()
                    saveCachedUrl(change.song.id, change.quality, change.url)
                }
            }
        }
        exoPlayerManager.onStreamQualityFailure = { requestId, error ->
            recoverLowerQuality(requestId, error)
        }
        exoPlayerManager.onPlayerError = { requestId, error ->
            if (requestId == playbackRequestId && pendingStream != null) {
                pendingStream = null
                val previous = activeStream
                val position = _progress.value.nowPlayTime
                scope.launch {
                    if (requestId == playbackRequestId && previous != null && pendingStream == null) {
                        loadReplacement(previous.url, position)
                        showError("音质切换失败，已尝试恢复原音质")
                    }
                }
            } else if (requestId == playbackRequestId) {
                handleStreamFailure(requestId, error)
            }
        }
        exoPlayerManager.onSeekAdjusted = { requestId, position ->
            // A paused player has no progress poll to correct a seek adjusted by the decoder.
            if (requestId == playbackRequestId) publishSeek(position)
        }
        exoPlayerManager.onDurationReady = { requestId, dur ->
            if (requestId == playbackRequestId) {
                _progress.update { it.copy(maxPlayTime = dur, maxPlayTimeStr = formatTime(dur)) }
            }
        }
    }

    /**
     * Save play state. Called on every song switch (ALWAYS saves listId/index).
     * Playback position (time) is only saved when isSavePlayTime is enabled.
     */
    private var lastSaveTime = 0L

    private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true; isLenient = true }

    private fun savePlayState(force: Boolean = false, capturePosition: Boolean = false) {
        try {
            val info = _currentMusicInfo.value ?: return
            val now = SystemClock.elapsedRealtime()
            if (!force && now - lastSaveTime < 1500) return  // throttle periodic saves only
            lastSaveTime = now
            val playInfo = _playInfo.value
            val prog = if (capturePosition && exoPlayerManager.currentRequestId == playbackRequestId) {
                val position = exoPlayerManager.currentPosition.coerceAtLeast(0L)
                val duration = exoPlayerManager.duration.takeIf { it > 0 } ?: _progress.value.maxPlayTime
                _progress.value.copy(
                    nowPlayTime = position,
                    maxPlayTime = duration,
                    progress = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f,
                    nowPlayTimeStr = formatTime(position),
                    maxPlayTimeStr = formatTime(duration)
                ).also { _progress.value = it }
            } else _progress.value
            val savedListId = playInfo.playerListId ?: listId ?: info.listId
            val editor = playStatePrefs.edit()
                .putString("listId", savedListId)
                .putInt("index", playInfo.playerPlayIndex)
                .putLong("time", if (isSavePlayTime) prog.nowPlayTime else 0L)
                .putLong("maxTime", prog.maxPlayTime)
            // Periodic checkpoints only write progress; queue JSON changes at explicit saves.
            if (force) {
                try {
                    val musicJson = json.encodeToString(cn.guoyujie666.music.compose.core.model.MusicInfo.serializer(), info.musicInfo)
                    editor.putString("lastMusic", musicJson)
                } catch (_: Exception) {}
                val pic = _albumArt.value
                if (pic != null) editor.putString("lastPic", pic) else editor.remove("lastPic")
                // Save current music list so playNext/playPrev works after app restart.
                editor.putBoolean("detachedDefaultQueue", detachedDefaultQueue)
                editor.putBoolean("currentIsTemporary", info.isTempPlay)
                if (info.isTempPlay) editor.putString("requestOrigin", info.listId) else editor.remove("requestOrigin")
                if (savedListId != "default" || detachedDefaultQueue) {
                    try {
                        val listJson = json.encodeToString(
                            kotlinx.serialization.builtins.ListSerializer(cn.guoyujie666.music.compose.core.model.MusicInfo.serializer()),
                            musicList
                        )
                        editor.putString("musicList", listJson)
                    } catch (_: Exception) {}
                }
            }
            editor.apply()
        } catch (_: Exception) {}
    }

    /**
     * Restore play state from storage. Always called on init.
     * Does NOT auto-play — that's controlled by startupAutoPlay.
     */
    private fun restorePlayState() {
        try {
            val savedListId = playStatePrefs.getString("listId", null) ?: "default"

            detachedDefaultQueue = savedListId == "default" && playStatePrefs.getBoolean("detachedDefaultQueue", false)
            val temporary = playStatePrefs.getBoolean("currentIsTemporary", false)
            // Restore last played music info (use saved listId, not hardcoded "default")
            val musicJson = playStatePrefs.getString("lastMusic", null)
            if (musicJson != null) {
                try {
                    val info = json.decodeFromString(cn.guoyujie666.music.compose.core.model.MusicInfo.serializer(), musicJson).canonicalizeSodaAlias()
                    val origin = if (temporary) playStatePrefs.getString("requestOrigin", savedListId) ?: savedListId else savedListId
                    _currentMusicInfo.value = PlayMusicInfo(musicInfo = info, listId = origin, isTempPlay = temporary)
                } catch (_: Exception) {}
            }

            // Restore album art
            val savedPic = playStatePrefs.getString("lastPic", null)
            if (savedPic != null) _albumArt.value = savedPic
            val savedIndex = playStatePrefs.getInt("index", 0).coerceAtLeast(if (temporary) -1 else 0)
            val savedTime = playStatePrefs.getLong("time", 0L)
            val savedMaxTime = playStatePrefs.getLong("maxTime", 0L)

            _progress.value = PlaybackProgress(
                nowPlayTime = if (isSavePlayTime) savedTime else 0L,
                maxPlayTime = savedMaxTime,
                progress = if (savedMaxTime > 0 && isSavePlayTime) savedTime.toFloat() / savedMaxTime else 0f,
                nowPlayTimeStr = formatTime(if (isSavePlayTime) savedTime else 0L),
                maxPlayTimeStr = formatTime(savedMaxTime)
            )

            this.listId = savedListId
            _playInfo.value = _playInfo.value.copy(playerListId = savedListId, playerPlayIndex = savedIndex)
            if (isSavePlayTime && savedTime > 0) {
                _currentMusicInfo.value?.musicInfo?.let { music ->
                    pendingSeek = PendingSeek(music.source, music.id, savedTime)
                }
            }

            // Restore music list so playNext/playPrev works after app restart
            if (savedListId == "default" && !detachedDefaultQueue) {
                replaceRegular(defaultList)
            } else {
                val savedMusicListJson = playStatePrefs.getString("musicList", null)
                if (savedMusicListJson != null) {
                    try {
                        val list = json.decodeFromString(
                            kotlinx.serialization.builtins.ListSerializer(cn.guoyujie666.music.compose.core.model.MusicInfo.serializer()),
                            savedMusicListJson
                        )
                        replaceRegular(list)
                    } catch (_: Exception) {}
                }
            }
        } catch (_: Exception) {}
    }

    /** An unloaded song's seek is never reusable by a different song. */
    private data class PendingSeek(val source: String, val songId: String, val positionMs: Long) {
        fun matches(music: MusicInfo) = source == music.source && songId == music.id
    }
    private var pendingSeek: PendingSeek? = null

    // === Initialization ===

    suspend fun initialize() {
        _status.update { it.copy(isIniting = true) }
        try {
            // Future: setup Media3 ExoPlayer instance here
            _status.update { it.copy(
                isInitialized = true,
                isRegisteredService = true,
                isIniting = false
            ) }
        } catch (e: Exception) {
            _status.update { it.copy(isIniting = false) }
            throw e
        }
    }

    // === Core Playback Control ===

    /** Get current default list for display/persistence */
    private val _defaultListVersion = MutableStateFlow(0L)
    val defaultListVersion: StateFlow<Long> = _defaultListVersion.asStateFlow()

    fun getDefaultList(): List<MusicInfo> = defaultList.toList()

    /** Bounded snapshot for the watch. Read on the player thread with currentMusicInfo. */
    fun watchQueuePreview(): List<MusicInfo> {
        val current = _currentMusicInfo.value ?: return emptyList()
        val index = _playInfo.value.playerPlayIndex
        if (current.isTempPlay || musicList.getOrNull(index)?.let { sameMusic(it, current.musicInfo) } != true) {
            return listOf(current.musicInfo)
        }
        val start = (index - 4).coerceAtLeast(0)
        return musicList.subList(start, minOf(start + 20, musicList.size)).toList()
    }

    /** Remove songs from the default list (试听列表) by IDs */
    fun removeFromDefaultList(ids: Set<String>) {
        defaultList.removeAll { it.id in ids }
        onListSongsRemoved("default", ids)
        saveDefaultList()
        _defaultListVersion.value++
    }

    /** Keep the playing queue in sync with single and multi-delete operations. */
    fun onListSongsRemoved(removedFrom: String, ids: Set<String>) {
        if (ids.isEmpty() || listId != removedFrom) return
        val current = _currentMusicInfo.value ?: return
        val previous = musicList
        val anchor = _playInfo.value.playerPlayIndex
        val remaining = regularEntries.filterNot { it.song.id in ids }
        if (remaining.size == previous.size) return
        regularEntries = remaining
        laterEntries = laterEntries.filterNot { it.listId == removedFrom && it.song.id in ids }
        clearPlayedList()
        if (remaining.isEmpty()) {
            stop()
            return
        }
        // Keep the last surviving predecessor as the anchor when the current song is gone.
        val newIndex = previous.take(anchor + 1).count { it.id !in ids } - 1
        _playInfo.update { it.copy(playerPlayIndex = newIndex) }
        if (current.listId == removedFrom && current.musicInfo.id in ids) {
            playNext(isAuto = false)
        } else {
            publishQueue()
            savePlayState(force = true)
        }
    }

    /** Add songs to default list (试听列表) without playing — used for import */
    fun addToDefaultList(songs: List<MusicInfo>) {
        val existingIds = defaultList.mapTo(mutableSetOf()) { it.id }
        val toAdd = songs.canonicalizeSodaList().filter { existingIds.add(it.id) }
        if (toAdd.isNotEmpty()) {
            defaultList.addAll(0, toAdd)
            saveDefaultList()
            _defaultListVersion.value++
        }
    }

    /** Replace the default list with a sorted/de-duplicated version */
    fun replaceDefaultList(songs: List<MusicInfo>) {
        defaultList.clear()
        defaultList.addAll(songs.canonicalizeSodaList())
        saveDefaultList()
        _defaultListVersion.value++
    }

    /**
     * Add song to default list (试听列表) at position 0 and play it.
     * Used from search results — each tap accumulates in the default list.
     */
    fun playFromDefault(musicInfo: MusicInfo) {
        val canonical = musicInfo.canonicalizeSodaAlias()
        defaultList.removeAll { it.id == canonical.id }
        defaultList.add(0, canonical)
        saveDefaultList()
        _defaultListVersion.value++
        playList("default", defaultList.toList(), 0)
    }

    /** Play a song within a specific list context (next/prev navigates that list) */
    fun playInList(listId: String, list: List<MusicInfo>, index: Int) {
        playList(listId, list, index)
    }

    private fun saveDefaultList() {
        syncDefaultQueue()
        try {
            val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
            val jsonStr = json.encodeToString(
                kotlinx.serialization.builtins.ListSerializer(cn.guoyujie666.music.compose.core.model.MusicInfo.serializer()),
                defaultList.toList()
            )
            playStatePrefs.edit().putString("default_list", jsonStr).apply()
        } catch (_: Exception) {}
    }

    private fun syncDefaultQueue() {
        if (listId != "default" || detachedDefaultQueue) return
        val oldIndex = _playInfo.value.playerPlayIndex
        val current = _currentMusicInfo.value
        val anchor = if (current?.isTempPlay == true) musicList.getOrNull(oldIndex) else current?.musicInfo
        replaceRegular(defaultList)
        val index = anchor?.let { song -> musicList.indexOfFirst { sameMusic(it, song) } } ?: -1
        _playInfo.value = _playInfo.value.copy(
            playerPlayIndex = if (index >= 0) index else (oldIndex - 1).coerceIn(-1, musicList.lastIndex)
        )
        if (current != null && !current.isTempPlay && index >= 0) currentEntry = regularEntries[index]
        clearPlayedList()
        publishQueue()
    }

    private fun loadDefaultList() {
        try {
            val jsonStr = playStatePrefs.getString("default_list", null) ?: return
            val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
            val list = json.decodeFromString(
                kotlinx.serialization.builtins.ListSerializer(cn.guoyujie666.music.compose.core.model.MusicInfo.serializer()),
                jsonStr
            )
            defaultList.clear()
            defaultList.addAll(list.canonicalizeSodaList())
        } catch (_: Exception) {}
    }

    /**
     * Play a list starting from a specific index.
     */
    fun playList(listId: String, list: List<MusicInfo>, index: Int = 0) {
        if (index !in list.indices) return
        savePlayState(force = true)
        this.listId = listId
        detachedDefaultQueue = false
        replaceRegular(list)
        // An explicit selection starts a fresh queue at this occurrence.
        laterEntries = emptyList()
        clearPlayedList()
        setPlayMusicInfo(listId, list[index].canonicalizeSodaAlias(), regularIndex = index)
        resetRandomNextMusicInfo()
        handlePlay()
    }

    /**
     * Play a specific song from the current list by its ID.
     */
    fun playListById(listId: String, musicId: String) {
        val list = musicList
        val index = list.indexOfFirst { it.id == musicId }
        if (index >= 0) {
            playList(listId, list, index)
        }
    }

    /**
     * Play/pause toggle.
     */
    fun togglePlay() {
        if (_isPlaying.value) pause() else play()
    }

    private fun sleepTimerPreferencesFrom(settings: AppSetting) = SleepTimerPreferences(
        minutes = parseSleepTimerMinutes(settings.timeoutExit),
        finishCurrentTrack = settings.timeoutExitPlayed,
    )

    @MainThread
    fun startSleepTimer(minutes: Int, finishCurrentTrack: Boolean): Boolean {
        if (!sleepTimerEngine.start(minutes, finishCurrentTrack)) return false
        scope.launch {
            try {
                settingsManager.updateSleepTimerPreferences(minutes, finishCurrentTrack)
            } catch (e: IOException) {
                Log.w("PlayerController", "Could not save sleep timer preferences", e)
            }
        }
        return true
    }

    @MainThread
    fun cancelSleepTimer() = sleepTimerEngine.cancel()

    fun play() {
        _currentMusicInfo.value ?: return
        playbackControlGeneration++
        playWhenReady = true
        _isPlaying.value = true
        if (qualityRecoveryJob?.isActive == true) {
            exoPlayerManager.beginPreparingPlayback(playbackRequestId)
            return
        }
        if (exoPlayerManager.currentRequestId != playbackRequestId) {
            // Resume a pending load, never the previous song's media item.
            if (playbackJob?.isActive != true) {
                handlePlay(recordHistory = false)
            } else {
                // Pause releases the preparation lock; resume must reacquire it for a pending URL.
                exoPlayerManager.beginPreparingPlayback(playbackRequestId)
            }
            return
        }
        cancelAutoSkip()
        exoPlayerManager.play()
        startProgressTracking()
    }

    fun pause() = pausePlayback(pausePlayer = true)

    private fun pausePlayback(pausePlayer: Boolean) {
        playbackControlGeneration++
        playWhenReady = false
        qualityRecoveryJob?.cancel()
        qualityRecoveryJob = null
        sleepTimerEngine.onPlaybackInterrupted()
        cancelAutoSkip()
        exoPlayerManager.cancelPreparingPlayback()
        if (pausePlayer) exoPlayerManager.pause()
        _isPlaying.value = false
        stopProgressTracking()
        savePlayState(force = true, capturePosition = true)
    }

    fun stop() {
        pause()
        playbackRequestId++
        playbackJob?.cancel()
        playbackJob = null
        lyricJob?.cancel()
        restoredMetadataJob?.cancel()
        pendingSeek = null
        exoPlayerManager.resetPlayback()
        clearPlayInfo()
        clearPlayedList()
        clearSavedPlayState()
    }

    private fun clearSavedPlayState() {
        try {
            playStatePrefs.edit()
                .remove("lastMusic")
                .remove("lastPic")
                .remove("musicList")
                .remove("detachedDefaultQueue")
                .remove("currentIsTemporary")
                .remove("requestOrigin")
                .remove("listId")
                .remove("index")
                .remove("time")
                .remove("maxTime")
                .apply()
        } catch (_: Exception) {}
    }

    /** The play intent can remain true while loading or buffering. */
    fun lyricPlaybackSpeed(): Float =
        if (exoPlayerManager.currentRequestId == playbackRequestId && exoPlayerManager.isPlaying) {
            exoPlayerManager.actualPlaybackSpeed.takeIf { it.isFinite() && it > 0f } ?: 0f
        } else 0f

    /** Main-thread, on-demand lyric clock; does not increase progress-bar emissions. */
    fun lyricPlaybackPosition(): Long =
        if (exoPlayerManager.currentRequestId == playbackRequestId) {
            exoPlayerManager.currentPosition.coerceAtLeast(0L)
        } else {
            _progress.value.nowPlayTime
        }

    /**
     * Seek to a specific position in milliseconds.
     */
    fun seekTo(positionMs: Long) {
        val music = _currentMusicInfo.value?.musicInfo ?: return
        val position = positionMs.coerceAtLeast(0L)
        if (exoPlayerManager.currentRequestId == playbackRequestId) {
            exoPlayerManager.seekTo(position)
            pendingSeek = null
        } else {
            pendingSeek = PendingSeek(music.source, music.id, position)
        }
        publishSeek(if (pendingSeek == null) exoPlayerManager.currentPosition else position)
        savePlayState(force = true)
    }

    private fun publishSeek(positionMs: Long) {
        val position = positionMs.coerceAtLeast(0L)
        _progress.update { current ->
            current.copy(
                nowPlayTime = position,
                progress = if (current.maxPlayTime > 0) (position.toFloat() / current.maxPlayTime).coerceIn(0f, 1f) else 0f,
                nowPlayTimeStr = formatTime(position),
                seekRevision = current.seekRevision + 1,
            )
        }
    }

    fun setVolume(vol: Float) {
        val clamped = vol.coerceIn(0f, 1f)
        _volume.value = clamped
        exoPlayerManager.setVolume(clamped)
        scope.launch {
            settingsManager.transformSettings { copy(volume = clamped) }
        }
    }

    fun setPlaybackRate(rate: Float) {
        val clamped = rate.coerceIn(0.5f, 2f)
        _playbackRate.value = clamped
        exoPlayerManager.setPlaybackSpeed(clamped)
        scope.launch {
            settingsManager.transformSettings { copy(playbackRate = clamped) }
        }
    }

    // === Play Next / Previous ===

    /**
     * Play the next song.
     * Implementation mirrors playNext() from src/core/player/player.ts.
     */
    fun playNext(isAuto: Boolean = true) {
        if (laterEntries.isNotEmpty()) {
            val next = laterEntries.first()
            laterEntries = laterEntries.drop(1)
            setPlayMusicInfo(next.listId, next.song, isTempPlay = true, temporary = next)
            handlePlay()
            return
        }
        val current = _currentMusicInfo.value ?: run { stop(); return }
        if (isAuto && _togglePlayMethod.value == MusicToggleModes.SINGLE_LOOP) {
            setPlayMusicInfo(current.listId, current.musicInfo, current.isTempPlay, regularIndex = _playInfo.value.playerPlayIndex, temporary = currentEntry)
            handlePlay(recordHistory = false)
            return
        }
        val list = musicList
        if (list.isEmpty()) { stop(); return }
        val mode = navigationMode(isAuto)
        if (mode == MusicToggleModes.RANDOM && playFromHistory(isNext = true)) return
        val index = navigationIndex(current)
        val nextIndex = when (mode) {
            MusicToggleModes.RANDOM -> randomIndex(list, current.musicInfo)
            MusicToggleModes.LIST, MusicToggleModes.NONE -> (index + 1).takeIf { it < list.size } ?: -1
            else -> (index + 1).mod(list.size)
        }
        if (nextIndex < 0) { stop(); return }
        setPlayMusicInfo(listId ?: "default", list[nextIndex], regularIndex = nextIndex)
        handlePlay()
    }

    /**
     * Play the previous song.
     * Ported from playPrev() in src/core/player/player.ts.
     */
    fun playPrev(isAuto: Boolean = false) {
        val current = _currentMusicInfo.value ?: run { stop(); return }
        val list = musicList
        if (list.isEmpty()) { stop(); return }
        val mode = navigationMode(isAuto)
        if (mode == MusicToggleModes.RANDOM && playFromHistory(isNext = false)) return
        val index = navigationIndex(current)
        val prevIndex = when {
            current.isTempPlay -> _playInfo.value.playerPlayIndex.coerceIn(list.indices)
            mode == MusicToggleModes.SINGLE_LOOP -> index
            mode == MusicToggleModes.RANDOM -> randomIndex(list, current.musicInfo)
            else -> (if (index < 0) list.size - 1 else index - 1).mod(list.size)
        }
        if (prevIndex < 0) { stop(); return }
        setPlayMusicInfo(listId ?: "default", list[prevIndex], regularIndex = prevIndex)
        handlePlay()
    }

    private fun navigationMode(isAuto: Boolean): String = when {
        isAuto -> _togglePlayMethod.value
        _togglePlayMethod.value == MusicToggleModes.RANDOM -> MusicToggleModes.RANDOM
        else -> MusicToggleModes.LIST_LOOP
    }

    /** Honor the exact duplicate occurrence; tolerate older/inconsistent restored indexes. */
    private fun navigationIndex(current: PlayMusicInfo): Int {
        val anchor = _playInfo.value.playerPlayIndex.coerceIn(-1, regularEntries.lastIndex)
        if (current.isTempPlay || regularEntries.getOrNull(anchor)?.let { sameMusic(it.song, current.musicInfo) } == true) {
            return anchor
        }
        return regularEntries.indexOfFirst { sameMusic(it.song, current.musicInfo) }.takeIf { it >= 0 } ?: anchor
    }

    private fun sameMusic(first: MusicInfo, second: MusicInfo): Boolean =
        first.id == second.id && first.source == second.source

    private fun randomIndex(list: List<MusicInfo>, current: MusicInfo): Int {
        val candidates = list.indices.filter { !sameMusic(list[it], current) }
        return if (candidates.isEmpty()) 0 else candidates.random()
    }

    private fun playFromHistory(isNext: Boolean): Boolean {
        val entry = getNextFromPlayedList(_currentMusicInfo.value ?: return false, isNext) ?: return false
        setPlayMusicInfo(entry.listId, entry.musicInfo, entry.isTempPlay)
        handlePlay(recordHistory = false)
        return true
    }

    // === Temp Play List (Play Later) ===

    fun addToTempPlayList(musicInfo: MusicInfo, listId: String? = this.listId) {
        laterEntries = laterEntries + newEntry(musicInfo, listId.orEmpty())
        publishQueue()
    }

    fun clearTempPlayList() {
        laterEntries = emptyList()
        publishQueue()
    }

    /** Resolve the key at the time of the gesture, never an index captured by a row. */
    @MainThread
    fun removeQueueEntry(key: Long): Boolean {
        if (currentEntry?.key == key) return false
        val later = laterEntries.indexOfFirst { it.key == key }
        if (later >= 0) {
            laterEntries = laterEntries.filterIndexed { i, _ -> i != later }
        } else {
            val index = regularEntries.indexOfFirst { it.key == key }
            if (index < 0) return false
            regularEntries = regularEntries.filterIndexed { i, _ -> i != index }
            _playInfo.update { info ->
                if (index <= info.playerPlayIndex) info.copy(playerPlayIndex = info.playerPlayIndex - 1) else info
            }
            if (listId == "default") detachedDefaultQueue = true
            // History is keyed by song, not occurrence. Don't resurrect a removed placement.
            clearPlayedList()
            resetRandomNextMusicInfo()
            savePlayState(force = true)
        }
        publishQueue()
        return true
    }

    /**
     * Apply one drop, not intermediate drag positions. The source and destination must
     * still exist. Passing null for beforeKey appends to that section. A request may
     * become an ordinary placement; reordering never invents a new priority request.
     */
    @MainThread
    fun moveQueueEntry(key: Long, toLater: Boolean, beforeKey: Long?): Boolean {
        if (key == currentEntry?.key || key == beforeKey) return false
        val fromLater = laterEntries.any { it.key == key }
        val from = if (fromLater) laterEntries else regularEntries
        val entry = from.firstOrNull { it.key == key } ?: return false
        if (toLater && !fromLater) return false
        val destination = if (toLater) laterEntries else regularEntries
        val moved = destination.toMutableList()
        if (fromLater == toLater) moved.remove(entry)
        val index = if (beforeKey == null) moved.size else moved.indexOfFirst { it.key == beforeKey }
        if (index < 0) return false
        val placed = if (fromLater && !toLater) entry.copy(listId = listId.orEmpty()) else entry
        moved.add(index, placed)
        if (moved == destination) return false
        if (toLater) {
            laterEntries = moved
        } else {
            // During Play Later, the regular cursor is the song to return *after*.
            // Anchor by occurrence across the edit, even if several recordings match.
            val anchor = regularEntries.getOrNull(_playInfo.value.playerPlayIndex)?.key
            if (fromLater) laterEntries = laterEntries.filterNot { it.key == key }
            regularEntries = moved
            _playInfo.update { it.copy(playerPlayIndex = regularEntries.indexOfFirst { row -> row.key == anchor }) }
            if (listId == "default") detachedDefaultQueue = true
            resetRandomNextMusicInfo()
            savePlayState(force = true)
        }
        publishQueue()
        return true
    }

    @MainThread
    fun playQueueEntry(key: Long): Boolean {
        if (key == currentEntry?.key) return false
        val next = laterEntries.firstOrNull { it.key == key }
        if (next != null) {
            laterEntries = laterEntries.filterNot { it.key == key }
            setPlayMusicInfo(next.listId, next.song, isTempPlay = true, temporary = next)
        } else {
            val index = regularEntries.indexOfFirst { it.key == key }
            if (index < 0) return false
            setPlayMusicInfo(listId ?: "default", regularEntries[index].song, regularIndex = index)
        }
        handlePlay()
        return true
    }

    // === Played List ===

    fun clearPlayedList() {
        playedList.clear()
        playedListIndex = -1
    }

    // === Dislike Current Song ===

    fun dislikeCurrentMusic() {
        val current = _currentMusicInfo.value ?: return
        // Add to dislike list (future: delegate to DislikeListManager)
        playNext(isAuto = true)
    }

    // === Private Helpers ===

    private fun resetStream() {
        qualityRecoveryJob?.cancel()
        qualityRecoveryJob = null
        initialStreamReady = false
        failedStreamUrls.clear()
        activeStream = null
        pendingStream = null
        _currentQuality.value = null
    }

    private fun handleStreamFailure(requestId: Long, error: String) {
        if (requestId != playbackRequestId) return
        _isPlaying.value = false
        stopProgressTracking()
        showError("播放出错: $error")
        // Preserve sleep-timer and delayed-skip behavior after exhausting available streams.
        if (playWhenReady && sleepTimerEngine.shouldStopAtTrackEnd(requestId)) pause()
        else scheduleAutoSkip(requestId)
    }

    /** A URL can resolve successfully but still be unavailable or undecodable. Retry only
     * during initial preparation, once per strictly lower tier, keeping the same track. */
    private fun recoverLowerQuality(requestId: Long, error: String): Boolean {
        val stream = activeStream ?: return false
        val attempts = playbackFallbackQualities(stream.quality).drop(1)
        if (requestId != playbackRequestId || initialStreamReady || pendingStream != null ||
            stream.song.isLocal || !playWhenReady || attempts.isEmpty()) return false
        if (qualityRecoveryJob?.isActive == true) return true
        failedStreamUrls.add(stream.url)
        val recoveryGeneration = playbackControlGeneration
        exoPlayerManager.beginPreparingPlayback(requestId)
        qualityRecoveryJob = scope.launch {
            var handedOff = false
            try {
                // A fully cached stream is independent of link expiration. Do not replace it.
                if (exoPlayerManager.validateAudioCache(stream.url, clearIncomplete = false)) {
                    handleStreamFailure(requestId, error)
                    return@launch
                }
                if (requestId != playbackRequestId || !playWhenReady) return@launch
                val settings = settingsManager.getSettings()
                val apiId = settings.apiSource
                // If the network changed during preparation, do not retry above its
                // current preferred tier. A remembered per-song choice still wins.
                val recoveryAttempts = if (settings.networkPlayQualityEnabled &&
                    rememberedQuality(_currentMusicInfo.value?.musicInfo) == null
                ) {
                    val cap = settings.preferredPlaybackQuality(currentPlaybackNetwork(context))
                    attempts.filter { it in playbackFallbackQualities(cap) }
                } else attempts
                cachePrefs.edit().remove(urlCacheKey(stream.song.id, stream.quality)).apply()
                val lower = withTimeoutOrNull(PREPARATION_RESOLVE_TIMEOUT_MS) {
                    for (tier in recoveryAttempts) {
                        val url = resolveUrl(stream.song, tier, playbackSource(stream.song, apiId), apiId)
                        currentCoroutineContext().ensureActive()
                        if (requestId != playbackRequestId || !playWhenReady) return@withTimeoutOrNull null
                        if (url.isEmpty() || url in failedStreamUrls) continue
                        return@withTimeoutOrNull tier to url
                    }
                    null
                }
                if (requestId != playbackRequestId || !playWhenReady) return@launch
                if (lower == null) {
                    handleStreamFailure(requestId, error)
                    return@launch
                }
                val (tier, url) = lower
                saveCachedUrl(stream.song.id, tier, url)
                activeStream = Stream(url, tier, stream.song)
                _currentQuality.value = tier
                val position = _progress.value.nowPlayTime
                publishSeek(position)
                qualityRecoveryJob = null
                loadReplacement(url, position)
                handedOff = true
                startProgressTracking()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (requestId == playbackRequestId && playWhenReady) handleStreamFailure(requestId, error)
            } finally {
                if (!handedOff && recoveryGeneration == playbackControlGeneration && autoSkipRequestId != requestId)
                    exoPlayerManager.endPreparingPlayback(requestId)
            }
        }
        return true
    }

    private val fastFallback = FastSourceFallback(maxParallel = 3, elapsedRealtime = SystemClock::elapsedRealtime)

    private fun playbackSource(song: MusicInfo, apiId: String): MusicSource? =
        if (isSodaSource(song.source)) {
            // Always use the Soda adapter's actual selected-script route. Never
            // use an arbitrary loaded bridge or guess a second alias after failure.
            if (song.hasUsableSodaIdentity()) aggregateSearch.getSource(KnownSources.SD) else null
        } else if (apiId.startsWith("user_api_")) sourceRegistry.getSource(apiId)
        else sourceRegistry.getSource(song.source) ?: aggregateSearch.getSource(song.source)

    private suspend fun resolveUrl(
        song: MusicInfo,
        quality: Quality,
        source: MusicSource?,
        apiId: String,
        probing: Boolean = false,
        failOnRateLimit: Boolean = false,
    ): String {
        if (isSodaSource(song.source) && !song.hasUsableSodaIdentity()) return ""
        val cached = getCachedUrl(song.id, quality)
        if (cached.isNotEmpty()) {
            if (exoPlayerManager.validateAudioCache(cached, clearIncomplete = !probing)) return cached
            currentCoroutineContext().ensureActive()
            if (!probing) cachePrefs.edit().remove(urlCacheKey(song.id, quality)).apply()
        }
        suspend fun request(provider: MusicSource?): String {
            if (provider == null) return ""
            if (provider is UserApiSourceBridge && isSodaSource(song.source)) {
                if (!provider.supportsPlaybackQuality(song, quality)) return ""
            } else if (provider is UserApiSource) {
                val supported = provider.apiInfo.sources?.get(song.source)?.qualitys
                if (!supported.isNullOrEmpty() && quality !in supported) return ""
            }
            val url = try {
                val result = provider.getMusicUrl(song, quality)
                val error = result.exceptionOrNull()
                if (failOnRateLimit && error?.isSourceRateLimited() == true) {
                    throw FastSourceRateLimitException(error)
                }
                result.getOrNull().orEmpty()
            } catch (e: CancellationException) {
                throw e
            } catch (e: FastSourceRateLimitException) {
                throw e
            } catch (e: Exception) {
                if (failOnRateLimit && e.isSourceRateLimited()) throw FastSourceRateLimitException(e)
                ""
            }
            currentCoroutineContext().ensureActive()
            return url.takeIf { song.isLocal || it.startsWith("https://") || it.startsWith("http://") }.orEmpty()
        }
        var url = request(source)
        if (url.isEmpty() && source != null && !apiId.startsWith("user_api_") && !isSodaSource(song.source)) {
            url = request(sourceRegistry.getAllSources().firstOrNull { it is UserApiSource })
        }
        if (url.isNotEmpty() && url != cached && !probing) exoPlayerManager.validateAudioCache(url)
        return url
    }

    suspend fun probeQuality(song: MusicInfo, quality: Quality): ProbedStream? {
        val stream = activeStream ?: return null
        if (qualityRecoveryJob?.isActive == true || song.isLocal || _currentMusicInfo.value?.musicInfo != song || quality !in playbackQualityOptions) return null
        val url = if (quality == stream.quality) stream.url else {
            val apiId = settingsManager.getSettings().apiSource
            val target = stream.song
            resolveUrl(target, quality, playbackSource(target, apiId), apiId, probing = true)
                .takeUnless { it == stream.url } ?: return null
        }
        if (!url.startsWith("https://") && !url.startsWith("http://")) return null
        val info = if (exoPlayerManager.validateAudioCache(url, clearIncomplete = false)) {
            exoPlayerManager.inspectCachedAudio(url)
        } else probeAudioStream(android.net.Uri.parse(url)) ?: return null
        return ProbedStream(url, info).takeIf { activeStream === stream && pendingStream == null }
    }

    @MainThread
    fun selectQuality(song: MusicInfo, quality: Quality, url: String?): Boolean {
        val stream = activeStream ?: return false
        if (_currentMusicInfo.value?.musicInfo != song || song.isLocal || pendingStream != null || qualityRecoveryJob?.isActive == true ||
            exoPlayerManager.currentRequestId != playbackRequestId || quality !in playbackQualityOptions
        ) return false
        if (quality == stream.quality) {
            qualityPrefs.edit().putString(song.id, quality).apply()
            return true
        }
        if (url == null || url == stream.url || (!url.startsWith("https://") && !url.startsWith("http://"))) return false
        pendingStream = stream.copy(url = url, quality = quality)
        val position = lyricPlaybackPosition()
        publishSeek(position)
        loadReplacement(url, position)
        return true
    }

    // Reuse the track request to preserve its lyrics, cover, queue history and sleep timer.
    private fun loadReplacement(url: String, position: Long) {
        val song = _currentMusicInfo.value?.musicInfo ?: return
        exoPlayerManager.playUrl(
            url, song.name, song.singer, _albumArt.value, _progress.value.maxPlayTime,
            requestId = playbackRequestId, startPositionMs = position, autoPlay = playWhenReady,
        )
    }

    private fun rememberedQuality(song: MusicInfo?): Quality? =
        song?.takeUnless { it.isLocal }?.let { qualityPrefs.getString(it.id, null) }
            ?.takeIf { it in playbackQualityOptions }

    private fun handlePlay(recordHistory: Boolean = true) {
        val playMusicInfo = _currentMusicInfo.value ?: return
        resetStream()
        sleepTimerEngine.onPlaybackInterrupted()
        val musicInfo = playMusicInfo.musicInfo
        val requestId = ++playbackRequestId
        playbackJob?.cancel()
        restoredMetadataJob?.cancel()
        if (recordHistory) addToPlayedList(playMusicInfo)
        cancelAutoSkip()
        stopProgressTracking()
        // Keep CPU awake while resolving the next URL after the previous audio ends.
        exoPlayerManager.beginPreparingPlayback(requestId)
        // Preserve the session timeline while the next URL is loading.
        exoPlayerManager.resetPlayback(clearMediaItems = false)
        lastSaveTime = 0L
        playWhenReady = true
        _isPlaying.value = true
        val seek = pendingSeek?.takeIf { it.matches(musicInfo) }
        pendingSeek = seek
        val start = seek?.positionMs ?: 0L
        val initial = initialProgress(musicInfo, start)
        val duration = initial.maxPlayTime
        _progress.value = initial
        _playbackLyricDocument.value = null
        _lyricLines.value = emptyList()
        val initialPic = loadCachedPic(musicInfo.id)?.takeIf(String::isNotBlank)
            ?: musicInfo.meta.picUrl?.takeIf(String::isNotBlank)
        _albumArt.value = initialPic
        commentPager.select(musicInfo)
        lastBluetoothTitle = ""
        startTrackLyrics(musicInfo, requestId)
        savePlayState(force = true)
        playbackJob = scope.launch {
            var handedOff = false
            try {
                val s = settingsManager.getSettings()
                currentCoroutineContext().ensureActive()
                if (requestId != playbackRequestId) return@launch
                val apiSourceId = s.apiSource

                val selectedSource = playbackSource(musicInfo, apiSourceId)

                // Only local I/O may join the first metadata update. Never wait for a cover network request.
                val cachedCover = initialPic?.let { url ->
                    async(Dispatchers.IO) { readCachedArtwork(musicInfo.id, url) }
                }
                var preparedBytes: ByteArray? = null
                launch artwork@{
                    try {
                        val pic = initialPic ?: withContext(Dispatchers.IO) {
                            (listOfNotNull(selectedSource) + aggregateSearch.allSources.filter { it.sourceId == musicInfo.source })
                                .distinctBy { it.sourceId }.firstNotNullOfOrNull { source ->
                                    try {
                                        source.getPic(musicInfo).getOrNull()?.takeIf(String::isNotBlank)
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (_: Exception) { null }
                                }
                        } ?: return@artwork
                        if (requestId != playbackRequestId) return@artwork
                        if (pic != initialPic) {
                            _albumArt.value = pic
                            savePlayState(force = true, capturePosition = true)
                        }
                        // A cache hit is always included in playUrl, regardless of coroutine ordering.
                        if (cachedCover?.await() != null) return@artwork
                        val bytes = withContext(Dispatchers.IO) {
                            downloadArtworkBytes(pic, musicInfo.id)
                        }
                        if (requestId != playbackRequestId) return@artwork
                        preparedBytes = bytes
                        if (exoPlayerManager.currentRequestId == requestId && (bytes != null || pic != initialPic)) {
                            exoPlayerManager.updateArtwork(pic, bytes)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w("PlayerController", "Artwork loading failed: ${e.message}")
                    }
                }

                val preferredQuality = rememberedQuality(musicInfo) ?: if (
                    musicInfo.isLocal || !s.networkPlayQualityEnabled
                ) {
                    s.playQuality
                } else {
                    // Sample the active default network for each new stream, not once
                    // at app startup. Never interrupt a playing song on network change.
                    s.preferredPlaybackQuality(currentPlaybackNetwork(context))
                }
                val resolved = withTimeoutOrNull(PREPARATION_RESOLVE_TIMEOUT_MS) {
                    val attempts = if (musicInfo.isLocal) listOf(preferredQuality)
                        else playbackFallbackQualities(preferredQuality)
                    if (s.fastToggleSource && !musicInfo.isLocal) {
                        val winner = fastFallback.resolve(
                            origin = musicInfo,
                            qualities = attempts,
                            apiId = apiSourceId,
                            search = { findFallbackSongs(musicInfo, musicInfo.source) },
                            resolveOrigin = { tier ->
                                resolveUrl(musicInfo, tier, selectedSource, apiSourceId, failOnRateLimit = true)
                                    .takeIf(String::isNotEmpty)?.let { ToggleResult(it, musicInfo, tier) }
                            },
                            resolveAlternate = { candidate, tier ->
                                // Probing avoids clearing or updating shared caches for losing hedges.
                                resolveUrl(candidate, tier, playbackSource(candidate, apiSourceId), apiSourceId,
                                    probing = true, failOnRateLimit = true)
                                    .takeIf(String::isNotEmpty)?.let { ToggleResult(it, candidate, tier) }
                            },
                        )
                        if (winner == null) Triple("", preferredQuality, null)
                        else {
                            val alternate = winner.takeUnless { sameMusic(it.candidate, musicInfo) }
                            if (alternate != null) exoPlayerManager.validateAudioCache(winner.url)
                            Triple(winner.url, winner.quality, alternate)
                        }
                    } else {
                        var quality = preferredQuality
                        var url = ""
                        for (tier in attempts) {
                            currentCoroutineContext().ensureActive()
                            quality = tier
                            url = resolveUrl(musicInfo, tier, selectedSource, apiSourceId)
                            if (url.isNotEmpty()) break
                        }
                        currentCoroutineContext().ensureActive()
                        val alternate = if (url.isEmpty() && !musicInfo.isLocal)
                            tryToggleSource(musicInfo, attempts, musicInfo.source, apiSourceId) else null
                        if (alternate != null) {
                            url = alternate.url
                            quality = alternate.quality
                        }
                        Triple(url, quality, alternate)
                    }
                }
                val (url, quality, alternate) = resolved ?: Triple("", preferredQuality, null)
                currentCoroutineContext().ensureActive()
                if (requestId != playbackRequestId) return@launch
                if (url.isNotEmpty()) {
                    saveCachedUrl(alternate?.candidate?.id ?: musicInfo.id, quality, url)
                    val artworkBytes = cachedCover?.await() ?: preparedBytes
                    if (requestId != playbackRequestId) return@launch
                    val startPosition = pendingSeek?.takeIf { it.matches(musicInfo) }?.positionMs ?: 0L
                    pendingSeek = null
                    if (!musicInfo.isLocal) {
                        activeStream = Stream(url, quality, alternate?.candidate ?: musicInfo)
                        _currentQuality.value = quality
                    }
                    exoPlayerManager.playUrl(
                        url, musicInfo.name, musicInfo.singer, _albumArt.value, duration,
                        requestId = requestId, startPositionMs = startPosition, autoPlay = playWhenReady,
                        artworkBytes = artworkBytes,
                    )
                    handedOff = true
                    cancelAutoSkip()
                    _isPlaying.value = playWhenReady
                    if (playWhenReady) startProgressTracking()
                    savePlayState(force = true)

                    // The actual audio version may have different timings. Keep any lyrics
                    // already on screen until matched lyrics for the alternate are ready.
                    alternate?.candidate?.takeUnless { sameMusic(it, musicInfo) }?.let { matched ->
                        startTrackLyrics(matched, requestId, fallback = musicInfo)
                    }
                } else {
                    _isPlaying.value = false
                    val hasUserApi = sourceRegistry.getAllSources()
                        .any { it is UserApiSource }
                    if (hasUserApi) {
                        showError("音源脚本解析失败或超时，请检查音源脚本")
                    } else {
                        showError("请先在设置→基本→管理自定义音源中导入并启用音源脚本")
                    }
                    scheduleAutoSkip(requestId)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                if (requestId != playbackRequestId) return@launch
                _isPlaying.value = false
                showError("播放失败: ${e.message}")
                scheduleAutoSkip(requestId)
            } finally {
                // The manager now owns a successful handoff until decoder-ready.
                // Failed requests transfer the lock to the bounded delayed auto-skip.
                if (!handedOff && autoSkipRequestId != requestId) exoPlayerManager.endPreparingPlayback(requestId)
            }
        }
    }

    private fun startTrackLyrics(music: MusicInfo, requestId: Long, fallback: MusicInfo? = null) {
        lyricJob?.cancel()
        lyricJob = scope.launch(Dispatchers.IO) {
            try {
                if (!loadTrackLyrics(music, requestId) && fallback != null) {
                    val needsLyrics = withContext(Dispatchers.Main) {
                        requestId == playbackRequestId && _lyricLines.value.isEmpty()
                    }
                    if (needsLyrics) loadTrackLyrics(fallback, requestId)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("PlayerController", "Lyric loading failed: ${e.message}")
            }
        }
    }

    private suspend fun loadTrackLyrics(music: MusicInfo, requestId: Long): Boolean {
        val cached = loadCachedLyric(music.id)
        val cachedLines = parseLyrics(cached)
        if (cachedLines.isNotEmpty()) {
            publishLyrics(requestId, cachedLines)
            if (!cached?.lxlyric.isNullOrBlank()) return true
        }

        val native = sourceRegistry.getSource(music.source) ?: aggregateSearch.getSource(music.source)
        val configured = settingsManager.getSettings().apiSource
            .takeIf { it.startsWith("user_api_") }?.let(sourceRegistry::getSource)
        val sources = if (isSodaSource(music.source)) {
            // Soda IDs are not interchangeable with unrelated lyric providers or aliases.
            listOfNotNull(aggregateSearch.getSource(KnownSources.SD)).takeIf { music.hasUsableSodaIdentity() }.orEmpty()
        } else (listOfNotNull(native, configured) + aggregateSearch.allSources).distinctBy { it.sourceId }
        for (source in sources) {
            currentCoroutineContext().ensureActive()
            val lyric = try {
                source.getLyric(music).getOrThrow()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                continue
            }
            currentCoroutineContext().ensureActive()
            val lines = parseLyrics(lyric)
            if (lines.isNotEmpty()) {
                publishLyrics(requestId, lines)
                saveCachedLyric(music.id, lyric)
                return true
            }
        }
        return cachedLines.isNotEmpty()
    }

    private fun parseLyrics(lyric: LyricInfo?): List<LyricLine> {
        if (lyric == null || lyric.lyric.isBlank()) return emptyList()
        return try {
            lrcParser.fromLyricInfo(lyric).lines
        } catch (e: Exception) {
            Log.w("PlayerController", "Lyric parsing failed: ${e.message}")
            emptyList()
        }
    }

    private suspend fun publishLyrics(requestId: Long, lines: List<LyricLine>) = withContext(Dispatchers.Main) {
        if (requestId != playbackRequestId) return@withContext
        _lyricLines.value = lines
        // Use the requested track's identity even when the lyrics come from
        // a matched alternate source (MediaSession retains the requested title).
        _playbackLyricDocument.value = _currentMusicInfo.value?.musicInfo?.let { song ->
            PlaybackLyricDocument(requestId, song.id, song.name, song.singer, song.meta.albumName, lines)
        }
    }

    private fun initialProgress(musicInfo: MusicInfo, start: Long): PlaybackProgress {
        val duration = parseIntervalMs(musicInfo.interval)
        return PlaybackProgress(
            nowPlayTime = start,
            maxPlayTime = duration,
            progress = if (duration > 0) (start.toFloat() / duration).coerceIn(0f, 1f) else 0f,
            nowPlayTimeStr = formatTime(start),
            maxPlayTimeStr = formatTime(duration)
        )
    }

    private fun setPlayMusicInfo(
        listId: String, musicInfo: MusicInfo, isTempPlay: Boolean = false,
        regularIndex: Int? = null, temporary: PlaybackQueueEntry? = null,
    ) {
        pendingSeek = null
        // Never publish a new song with the previous song's elapsed time, even while
        // the old Media3 timeline is retained for the notification during URL lookup.
        _progress.value = initialProgress(musicInfo, 0L)
        _currentMusicInfo.value = PlayMusicInfo(musicInfo, listId, isTempPlay)
        // Temporary items keep the main queue's position as their return point.
        currentEntry = if (isTempPlay) temporary ?: newEntry(musicInfo, listId) else {
            val idx = regularIndex ?: musicList.indexOfFirst { sameMusic(it, musicInfo) }
            _playInfo.value = _playInfo.value.copy(playerPlayIndex = idx, playerListId = listId)
            regularEntries.getOrNull(idx) ?: newEntry(musicInfo, listId)
        }
        publishQueue()
    }

    private fun clearPlayInfo() {
        resetStream()
        commentPager.select(null)
        _currentMusicInfo.value = null
        currentEntry = null
        publishQueue()
        _playInfo.value = PlayInfo()
        _playbackLyricDocument.value = null
        _lyricLines.value = emptyList()
        _albumArt.value = null
        _progress.value = PlaybackProgress()
    }

    private fun addToPlayedList(item: PlayMusicInfo) {
        while (playedList.lastIndex > playedListIndex) playedList.removeAt(playedList.lastIndex)
        val last = playedList.lastOrNull()
        if (last == null || last.listId != item.listId || !sameMusic(last.musicInfo, item.musicInfo)) {
            playedList.add(item)
        }
        playedListIndex = playedList.lastIndex
    }

    /**
     * Find the next/previous song from the played list.
     * Scans played list entries to find valid songs that still exist in current list.
     */
    private fun getNextFromPlayedList(
        current: PlayMusicInfo,
        isNext: Boolean
    ): PlayMusicInfo? {
        if (playedListIndex !in playedList.indices) return null
        val direction = if (isNext) 1 else -1
        var i = playedListIndex + direction
        while (i in playedList.indices) {
            val entry = playedList[i]
            if (!sameMusic(entry.musicInfo, current.musicInfo) && entry.listId == listId &&
                musicList.any { sameMusic(it, entry.musicInfo) }) {
                playedListIndex = i
                return entry
            }
            i += direction
        }
        return null
    }

    private fun resetRandomNextMusicInfo() {
        randomNextMusicInfo = null
    }

    // === Progress Tracking ===

    /**
     * Start polling ExoPlayer for real playback position.
     * Updates once per second; explicit seeks and song changes still update immediately.
     */
    private fun startProgressTracking() {
        progressJob?.cancel()
        progressJob = scope.launch {
            // Don't reset position here — the first poll picks up the real position.
            // (handlePlay already cleared position, or seekTo set it for resume.)
            val requestId = playbackRequestId
            while (_isPlaying.value && requestId == playbackRequestId &&
                exoPlayerManager.currentRequestId == requestId) {
                val pos = exoPlayerManager.currentPosition
                val dur = exoPlayerManager.duration
                // Prefer ExoPlayer's detected duration; fall back to API interval if player can't detect it
                val effectiveDur = if (dur > 0) dur else _progress.value.maxPlayTime
                if (effectiveDur > 0) {
                    _progress.update {
                        it.copy(
                            nowPlayTime = pos,
                            maxPlayTime = effectiveDur,
                            progress = (pos.toFloat() / effectiveDur).coerceIn(0f, 1f),
                            nowPlayTimeStr = formatTime(pos),
                            maxPlayTimeStr = formatTime(effectiveDur)
                        )
                    }
                } else {
                    // Duration completely unknown — still show elapsed time ticking
                    _progress.update {
                        it.copy(nowPlayTime = pos, nowPlayTimeStr = formatTime(pos))
                    }
                }
                // Throttle by elapsed time, so seeking backward never stalls checkpoints.
                if (pos > 0) savePlayState()
                // Bluetooth lyric: push current lyric line to notification
                if (bluetoothLyricEnabled) {
                    val lines = _lyricLines.value
                    val line = lines.lastOrNull { it.timeMs <= pos }
                    if (line != null && line.text.isNotEmpty()) {
                        val info = _currentMusicInfo.value?.musicInfo
                        val title = line.text
                        val artist = info?.let { "${it.name} - ${it.singer}" } ?: ""
                        if (title != lastBluetoothTitle) {
                            lastBluetoothTitle = title
                            exoPlayerManager.setMediaMetadata(title, artist, _albumArt.value)
                        }
                    }
                } else if (lastBluetoothTitle.isNotEmpty()) {
                    // Restore original metadata when bluetooth lyric is turned off
                    lastBluetoothTitle = ""
                    val info = _currentMusicInfo.value?.musicInfo
                    if (info != null) {
                        exoPlayerManager.setMediaMetadata(info.name, info.singer, _albumArt.value)
                    }
                }
                delay(1000)
            }
        }
    }

    private fun stopProgressTracking() {
        progressJob?.cancel()
        progressJob = null
    }

    private fun scheduleAutoSkip(requestId: Long) {
        if (requestId != playbackRequestId || !playWhenReady) return
        cancelAutoSkip()
        autoSkipRequestId = requestId
        exoPlayerManager.beginPreparingPlayback(requestId)
        autoSkipJob = scope.launch {
            delay(5000)
            if (autoSkipRequestId != requestId) return@launch
            autoSkipRequestId = null
            autoSkipJob = null
            try {
                if (requestId == playbackRequestId && playWhenReady) {
                    // A failed song must not bypass an elapsed sleep timer or single-repeat mode.
                    if (sleepTimerEngine.shouldStopAtTrackEnd(requestId)) pause() else playNext(isAuto = false)
                }
            } finally {
                exoPlayerManager.endPreparingPlayback(requestId)
            }
        }
    }

    private fun cancelAutoSkip() {
        autoSkipJob?.cancel()
        autoSkipJob = null
        autoSkipRequestId?.let(exoPlayerManager::endPreparingPlayback)
        autoSkipRequestId = null
    }

    /**
     * Try to find a playable URL from other music sources when the primary source fails.
     * Ported from RN's getOnlineOtherSourceMusicUrl + getOtherSource + findMusic.
     */
    /** Result of auto source toggle: URL found and the candidate song info (for lyrics). */
    private data class ToggleResult(val url: String, val candidate: MusicInfo, val quality: Quality)

    private suspend fun findFallbackSongs(
        musicInfo: MusicInfo,
        excludeSource: String?,
    ): List<MusicInfo> {
        if (isSodaSource(musicInfo.source) && !musicInfo.hasUsableSodaIdentity()) return emptyList()
        val keyword = "${musicInfo.name} ${musicInfo.singer}".trim()
        if (keyword.isBlank()) return emptyList()
        val exclude = if (excludeSource?.let(::isSodaSource) == true) KnownSources.SD else excludeSource
        val candidates = searchFallbackSources(
            aggregateSearch.allSources.filter { it.sourceId != exclude },
            keyword,
        ).flatMap { it.list }
        currentCoroutineContext().ensureActive()
        if (candidates.isEmpty()) return emptyList()

        // Match the best candidate by name + singer similarity (ported from RN's findMusic)
        val filterStr = { s: CharSequence ->
            s.toString().lowercase().replace(Regex("""\s|'|\.|,|，|&|"|、|\(|\)|（|）|`|~|-|<|>|\||\/|\]|\[|!|！"""), "")
        }
        val fName = filterStr(musicInfo.name)
        val fSinger = filterStr(musicInfo.singer)

        val scored = candidates.map { candidate ->
            val cName = filterStr(candidate.name)
            val cSinger = filterStr(candidate.singer)
            var score = 0
            if (cName == fName) score += 100
            else if (cName.contains(fName) || fName.contains(cName)) score += 60
            else if (cName.length > 2 && fName.length > 2) {
                val common = cName.commonPrefixWith(fName).length + cName.commonSuffixWith(fName).length
                if (common > 2) score += 30
            }
            if (cSinger == fSinger) score += 50
            else if (cSinger.isNotEmpty() && (cSinger.contains(fSinger) || fSinger.contains(cSinger))) score += 30
            Pair(candidate, score)
        }
            .filter { it.second >= 50 }
            .sortedByDescending { it.second }
            .map { it.first }

        return scored
    }

    private suspend fun tryToggleSource(
        musicInfo: MusicInfo,
        qualities: List<Quality>,
        excludeSource: String?,
        apiId: String,
    ): ToggleResult? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val scored = findFallbackSongs(musicInfo, excludeSource)
        // Same quality ladder and ranking as before. Only the search is concurrent
        // when fast switching is disabled.
        for (quality in qualities) {
            for (candidate in scored) {
                currentCoroutineContext().ensureActive()
                val url = resolveUrl(candidate, quality, playbackSource(candidate, apiId), apiId)
                if (url.isNotEmpty()) return@withContext ToggleResult(url, candidate, quality)
            }
        }
        null
    }

    // ── Cache helpers ──────────────────────────────────────────
    private val cachePrefs = context.getSharedPreferences("lx_cache", android.content.Context.MODE_PRIVATE)

    private fun urlCacheKey(songId: String, quality: String) = "@url__${songId}_$quality"

    private fun getCachedUrl(songId: String, quality: String): String {
        return cachePrefs.getString(urlCacheKey(songId, quality), null) ?: ""
    }

    private fun saveCachedUrl(songId: String, quality: String, url: String) {
        cachePrefs.edit().putString(urlCacheKey(songId, quality), url).apply()
    }

    private fun loadCachedLyric(songId: String): cn.guoyujie666.music.compose.core.model.LyricInfo? {
        return try {
            val json = cachePrefs.getString("@lyric__$songId", null) ?: return null
            kotlinx.serialization.json.Json { ignoreUnknownKeys = true; isLenient = true }
                .decodeFromString(cn.guoyujie666.music.compose.core.model.LyricInfo.serializer(), json)
        } catch (_: Exception) { null }
    }

    private fun saveCachedLyric(songId: String, info: cn.guoyujie666.music.compose.core.model.LyricInfo) {
        try {
            val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
                .encodeToString(cn.guoyujie666.music.compose.core.model.LyricInfo.serializer(), info)
            cachePrefs.edit().putString("@lyric__$songId", json).apply()
        } catch (_: Exception) {}
    }

    private fun loadCachedPic(songId: String): String? {
        return cachePrefs.getString("@pic__$songId", null)
    }

    private fun readCachedArtwork(songId: String, url: String): ByteArray? = try {
        val file = java.io.File(java.io.File(context.cacheDir, "covers"), "${songId.substringAfterLast('/')}.jpg")
        if (url == loadCachedPic(songId) && file.length() in 1L..4_194_304L) file.readBytes() else null
    } catch (_: Exception) {
        null
    }

    /**
     * Download album art as byte[] for MediaSession metadata.
     * Returns JPEG bytes suitable for MediaMetadata.artworkData.
     */
    private fun downloadArtworkBytes(url: String, songId: String): ByteArray? {
        try {
            val conn = java.net.URL(url).openConnection() as java.net.HttpURLConnection
            conn.connectTimeout = 10000; conn.readTimeout = 10000
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; WOW64) AppleWebKit/537.36")
            conn.instanceFollowRedirects = true
            val bitmap = try {
                conn.inputStream.use { android.graphics.BitmapFactory.decodeStream(it) }
            } finally {
                conn.disconnect()
            }
            if (bitmap != null) {
                val baos = java.io.ByteArrayOutputStream()
                bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, baos)
                val bytes = baos.toByteArray()
                try {
                    val cacheDir = java.io.File(context.cacheDir, "covers").apply { mkdirs() }
                    val tmp = java.io.File.createTempFile("cover", ".tmp", cacheDir)
                    try {
                        tmp.writeBytes(bytes)
                        if (tmp.renameTo(java.io.File(cacheDir, "${songId.substringAfterLast('/')}.jpg"))) {
                            cachePrefs.edit().putString("@pic__$songId", url).apply()
                        }
                    } finally {
                        tmp.delete()
                    }
                } catch (_: java.io.IOException) { /* Display the image even if storage is full. */ }
                return bytes
            }
        } catch (e: Exception) {
            android.util.Log.w("PlayerController", "Failed to download artwork bytes: ${e.message}")
        }
        return null
    }

    private fun formatTime(ms: Long): String {
        val totalSeconds = ms / 1000
        val m = totalSeconds / 60
        val s = totalSeconds % 60
        return "${m.toString().padStart(2, '0')}:${s.toString().padStart(2, '0')}"
    }

    /** Parse "MM:SS" or "M:SS" interval string to milliseconds. Returns 0 on failure. */
    private fun parseIntervalMs(interval: String?): Long {
        if (interval.isNullOrBlank()) return 0L
        val parts = interval.trim().split(":")
        if (parts.size != 2) return 0L
        val minutes = parts[0].toLongOrNull() ?: return 0L
        val seconds = parts[1].toLongOrNull() ?: return 0L
        return (minutes * 60 + seconds) * 1000
    }

    // === Cleanup ===
    fun destroy() {
        cancelSleepTimer()
        savePlayState(force = true, capturePosition = true)
        playWhenReady = false
        playbackRequestId++
        playbackJob?.cancel()
        lyricJob?.cancel()
        restoredMetadataJob?.cancel()
        cancelAutoSkip()
        stopProgressTracking()
        exoPlayerManager.resetPlayback()
        _isPlaying.value = false
        pendingSeek = null
        clearPlayInfo()
    }
}
