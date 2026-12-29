package cn.guoyujie666.music.compose.wear

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import cn.guoyujie666.music.compose.core.audio.SoundEffectController
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.diagnostics.CrashActivity
import cn.guoyujie666.music.compose.core.update.UpdateManager
import cn.guoyujie666.music.compose.core.update.ReleaseTarget
import cn.guoyujie666.music.compose.wear.comment.WearCommentController
import cn.guoyujie666.music.compose.wear.discover.WearDiscoverController
import cn.guoyujie666.music.compose.wear.discover.parseSongListInput
import cn.guoyujie666.music.compose.wear.download.WearDownloadController
import cn.guoyujie666.music.compose.wear.download.WearEnqueueDownloadResult
import cn.guoyujie666.music.compose.wear.filepicker.WearFileRepository
import cn.guoyujie666.music.compose.wear.filepicker.WearStorageRoot
import cn.guoyujie666.music.compose.wear.library.WearBackupActionResult
import cn.guoyujie666.music.compose.wear.library.WearLibraryController
import cn.guoyujie666.music.compose.wear.library.toLocalMusicInfoFallback
import cn.guoyujie666.music.compose.wear.library.toMusicInfo
import cn.guoyujie666.music.compose.wear.lyrics.WearLyricsController
import cn.guoyujie666.music.compose.wear.settings.WearSettingsController
import cn.guoyujie666.music.compose.wear.sync.WearSyncController
import cn.guoyujie666.music.compose.wear.sync.lyricSong
import cn.guoyujie666.music.compose.wear.system.LxWearTileService
import cn.guoyujie666.music.compose.wear.userapi.WearResolveUrlResult
import cn.guoyujie666.music.compose.wear.userapi.WearUserApiController
import cn.guoyujie666.music.compose.wearsync.PlaybackTarget
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

@androidx.annotation.OptIn(UnstableApi::class)
@AndroidEntryPoint
class WearActivity : ComponentActivity() {
    @Inject internal lateinit var libraryController: WearLibraryController
    @Inject internal lateinit var streams: WearStreamResolver
    @Inject internal lateinit var userApiController: WearUserApiController
    @Inject internal lateinit var discoverController: WearDiscoverController
    @Inject internal lateinit var lyricsController: WearLyricsController
    @Inject internal lateinit var commentController: WearCommentController
    @Inject internal lateinit var downloadController: WearDownloadController
    @Inject internal lateinit var updates: UpdateManager
    @Inject internal lateinit var settingsController: WearSettingsController
    @Inject internal lateinit var soundEffectController: SoundEffectController
    @Inject internal lateinit var syncController: WearSyncController

    private lateinit var player: WearPlayerConnection
    private lateinit var fileRepository: WearFileRepository
    private var library by mutableStateOf<WearLocalLibraryState>(WearLocalLibraryState.PermissionRequired)
    private var storageRoots by mutableStateOf<List<WearStorageRoot>>(emptyList())
    private var hasAllFilesAccess by mutableStateOf(false)
    private var canWriteSharedFiles by mutableStateOf(false)
    private var lastBackupResult by mutableStateOf<WearBackupActionResult?>(null)
    private var onlineSongs by mutableStateOf<Map<String, MusicInfo>>(emptyMap())
    private var sourceSwitchOrigin by mutableStateOf<MusicInfo?>(null)
    private var sourceSwitchAlternatives by mutableStateOf<List<MusicInfo>>(emptyList())
    private var sourceSwitchLoading by mutableStateOf(false)
    private var needsCustomSourcePrompt by mutableStateOf(false)
    private var openNowPlaying by mutableStateOf(false)
    private var tileLaunchTarget by mutableStateOf<String?>(null)
    private var libraryLoad: Job? = null
    private var storageAccessLoad: Job? = null
    private var deferredStartupJob: Job? = null
    private var onlinePlayJob: Job? = null
    private var sourceSwitchJob: Job? = null
    private val audioPermission = wearAudioReadPermission()

    private val requestStoragePermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        refreshStorageAccess()
        refreshLibrary()
    }

    private val requestAllFiles = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        refreshStorageAccess()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        tileLaunchTarget = intent?.getStringExtra(LxWearTileService.EXTRA_TILE_TARGET)
        player = WearPlayerConnection(applicationContext)
        fileRepository = WearFileRepository(applicationContext)

        setContent {
            val playback by player.state.collectAsStateWithLifecycle()
            val playlistState by libraryController.uiState.collectAsStateWithLifecycle()
            val userApiState by userApiController.uiState.collectAsStateWithLifecycle()
            val searchState by discoverController.searchState.collectAsStateWithLifecycle()
            val plazaState by discoverController.plazaState.collectAsStateWithLifecycle()
            val onlinePlaylistState by discoverController.onlinePlaylistState.collectAsStateWithLifecycle()
            val leaderboardState by discoverController.leaderboardState.collectAsStateWithLifecycle()
            val lyricsState by lyricsController.uiState.collectAsStateWithLifecycle()
            val commentsState by commentController.state.collectAsStateWithLifecycle()
            val downloadsState by downloadController.uiState.collectAsStateWithLifecycle()
            val settingsState by settingsController.uiState.collectAsStateWithLifecycle()
            val soundEffectState by soundEffectController.settings.collectAsStateWithLifecycle()
            val syncState by syncController.uiState.collectAsStateWithLifecycle()

            val knownOnlineSongs = remember(onlineSongs, playback.currentOnlineSong) {
                val restored = playback.currentOnlineSong
                if (restored != null) onlineSongs + (restored.id to restored)
                else onlineSongs
            }
            val remoteTrack = syncState.remotePlayback.currentTrack
            LaunchedEffect(syncState.target, remoteTrack, playback.currentMediaId, playback.currentTrack, knownOnlineSongs, playlistState, library) {
                if (syncState.target == PlaybackTarget.Phone) {
                    lyricsController.loadForSong(remoteTrack?.lyricSong())
                    return@LaunchedEffect
                }
                val current = playback.currentTrack
                if (current == null) {
                    lyricsController.loadForSong(null)
                } else {
                    val mediaId = playback.currentMediaId ?: current.mediaId
                    val resolved = mediaId?.let { knownOnlineSongs[it] }
                        ?: mediaId?.let { id ->
                            playlistState.songsByListId.values.asSequence().flatten().firstOrNull { it.id == id }
                        }
                        ?: mediaId?.let { id ->
                            (library as? WearLocalLibraryState.Loaded)?.tracks
                                ?.firstOrNull { it.uri.toString() == id }
                                ?.toMusicInfo()
                        }
                        ?: current.toLocalMusicInfoFallback(mediaId)
                    lyricsController.loadForSong(resolved)
                }
            }

            val playlistCallbacks = remember(libraryController, player) {
                WearPlaylistCallbacks(
                    onCreatePlaylist = { name -> libraryController.createPlaylist(name)?.id },
                    onRenamePlaylist = { listId, newName -> libraryController.renamePlaylist(listId, newName) },
                    onDeletePlaylist = { listId -> libraryController.deletePlaylist(listId) },
                    onToggleLove = { song -> libraryController.toggleLove(song) },
                    onAddSongsToPlaylist = { targetId, songs -> libraryController.addSongsToPlaylist(targetId, songs) },
                    onMoveSongs = { fromId, toId, songs -> libraryController.moveSongs(fromId, toId, songs) },
                    onRemoveSong = { listId, songId -> libraryController.removeSong(listId, songId) },
                    onRemoveSongs = { listId, songIds -> libraryController.removeSongs(listId, songIds) },
                    onSortPlaylist = { listId, field, order -> libraryController.sortPlaylist(listId, field, order) },
                    onSaveReorder = { listId, reordered -> libraryController.saveReorderedSongs(listId, reordered) },
                    onCleanDuplicates = { listId, indices -> libraryController.cleanDuplicates(listId, indices) },
                    onPlayPlaylistSongs = ::playMusicInfoList,
                    onAddMusicPlayNext = { song ->
                        song.toQueueItem()?.let(player::addPlayNext) ?: false
                    },
                    onExportBackup = { kind, dir, singleListId ->
                        lifecycleScope.launch {
                            lastBackupResult = libraryController.exportBackup(kind, dir, singleListId)
                        }
                    },
                    onImportBackup = { file ->
                        lifecycleScope.launch {
                            lastBackupResult = libraryController.importBackup(file)
                        }
                    },
                )
            }

            val phase3State = WearPhase3State(
                userApi = userApiState,
                search = searchState,
                plaza = plazaState,
                onlinePlaylist = onlinePlaylistState,
                leaderboard = leaderboardState,
                lyrics = lyricsState,
                comments = commentsState,
                sourceSwitchOrigin = sourceSwitchOrigin,
                sourceSwitchAlternatives = sourceSwitchAlternatives,
                sourceSwitchLoading = sourceSwitchLoading,
                knownOnlineSongs = knownOnlineSongs,
                needsCustomSourcePrompt = needsCustomSourcePrompt,
                openNowPlaying = openNowPlaying,
            )

            val phase3Callbacks = remember(userApiController, discoverController, lyricsController, commentController, player) {
                WearPhase3Callbacks(
                    onImportScriptFile = { file ->
                        lifecycleScope.launch { userApiController.importFromFile(file) }
                    },
                    onImportScriptUrl = { url ->
                        lifecycleScope.launch { userApiController.importFromUrl(url) }
                    },
                    onSelectUserApi = userApiController::selectSource,
                    onDeleteUserApi = userApiController::removeSource,
                    onReleaseUserApiEngine = userApiController::releaseIdleEngineNow,
                    onDismissUserApiUpdateAlert = userApiController::dismissUpdateAlert,
                    onDismissNoCustomSourcePrompt = { needsCustomSourcePrompt = false },
                    onNowPlayingShown = { openNowPlaying = false },
                    watchPositionMs = player::currentPositionMs,
                    probeQuality = streams::probeQuality,
                    onSelectSongQuality = player::selectQuality,
                    onEnsureHotSearch = discoverController::ensureHotSearchLoaded,
                    onSearch = { query -> discoverController.search(query, reset = true) },
                    onClearSearch = discoverController::clearSearch,
                    fetchSearchSuggestions = discoverController::fetchSuggestions,
                    onSearchLoadMore = { discoverController.search(discoverController.searchState.value.query, reset = false) },
                    onSwitchSearchTab = discoverController::setSearchTab,
                    onCycleSearchSource = discoverController::cycleSearchSource,
                    onClearSearchHistory = discoverController::clearHistory,
                    onLoadPlaza = { discoverController.loadPlaza(reset = true) },
                    onPlazaLoadMore = { discoverController.loadPlaza(reset = false) },
                    onCyclePlazaSource = discoverController::cyclePlazaSource,
                    onTogglePlazaSort = discoverController::togglePlazaSort,
                    onSelectPlazaTag = discoverController::selectPlazaTag,
                    onOpenSongList = { source, id, title, pic ->
                        discoverController.openOnlinePlaylist(source, id, title, pic)
                    },
                    onOpenSongListByInput = { raw ->
                        val parsed = parseSongListInput(raw, discoverController.plazaState.value.source)
                        if (parsed != null) {
                            discoverController.openOnlinePlaylist(parsed.first, parsed.second)
                            true
                        } else {
                            false
                        }
                    },
                    onToggleCollectOnlinePlaylist = { discoverController.toggleCollectOnlinePlaylist() },
                    onSyncCollectedOnlinePlaylist = discoverController::syncCollectedOnlinePlaylist,
                    onLoadMoreOnlinePlaylist = discoverController::loadMoreOnlinePlaylist,
                    onLoadLeaderboards = { discoverController.loadLeaderboards() },
                    onCycleLeaderboardSource = discoverController::cycleLeaderboardSource,
                    onOpenLeaderboardBoard = discoverController::openLeaderboardDetail,
                    onLoadMoreLeaderboardSongs = discoverController::loadMoreLeaderboardSongs,
                    onUpdateLyricsSettings = lyricsController::updateSettings,
                    onSearchLyricSources = lyricsController::searchLyricSources,
                    onSelectLyricCandidate = lyricsController::applyLyricCandidate,
                    onResetLyricSource = lyricsController::resetLyricSource,
                    onSelectCommentSong = commentController::selectSong,
                    onRefreshComments = commentController::refresh,
                    onLoadMoreComments = commentController::loadMore,
                    onRetryComments = commentController::retry,
                    onStartSourceSwitch = ::startSourceSwitch,
                    onSelectAlternativeSource = { alt -> playOnlineSongsAsync(listOf(alt), 0) },
                    onPlaySearchSong = { songs, index ->
                        playOnlineSongsAsync(songs, index, recordTrial = true, useTrialQueue = true)
                    },
                    onPlayTrialSong = { songs, index -> playOnlineSongsAsync(songs, index, recordTrial = true) },
                    onPlayOnlineSongs = { songs, index -> playOnlineSongsAsync(songs, index) },
                    onAddOnlinePlayNext = ::addOnlinePlayNextAsync,
                )
            }

            val autoCheck by updates.enabled.collectAsStateWithLifecycle()
            val availableUpdate by updates.available.collectAsStateWithLifecycle()
            val phase4State = WearPhase4State(
                autoCheck = autoCheck,
                availableUpdate = availableUpdate,
                downloads = downloadsState,
                settings = settingsState,
                soundEffect = soundEffectState,
                tileLaunchTarget = tileLaunchTarget,
            )

            val phase4Callbacks = remember(downloadController, settingsController, soundEffectController, player) {
                WearPhase4Callbacks(
                    onAutoCheckChange = updates::setEnabled,
                    onDismissUpdate = updates::dismiss,
                    checkUpdates = { proxy ->
                        updates.checkManually(ReleaseTarget.Wear, BuildConfig.VERSION_CODE.toLong(), proxy)
                    },
                    onDownloadSong = { song ->
                        lifecycleScope.launch {
                            if (downloadController.enqueueSong(song) == WearEnqueueDownloadResult.NoCustomSource) {
                                needsCustomSourcePrompt = true
                            }
                        }
                    },
                    onDownloadSongs = { songs ->
                        downloadController.enqueuePlaylist(songs) {
                            needsCustomSourcePrompt = true
                        }
                    },
                    onCancelDownloadTask = downloadController::cancelTask,
                    onClearCompletedDownloads = downloadController::clearCompleted,
                    onPlayDownloadedFiles = { files, index ->
                        index in files.indices && playOnWatch(files.map { it.toMediaItem() }, index)
                    },
                    onDeleteDownloadedFile = downloadController::deleteDownloadedFile,
                    onUpdateDownloadPolicy = downloadController::updatePolicy,
                    onRefreshStorageStats = {
                        downloadController.refreshDownloadedFiles()
                        settingsController.refreshCacheUsage()
                    },
                    onSelectTrialPosition = settingsController::setTrialSongsAtTop,
                    onSelectPlayQuality = settingsController::setPlayQuality,
                    onToggleAudioOffload = { enabled ->
                        settingsController.setAudioOffload(enabled)
                        player.dispatch(WearPlaybackAction.SetAudioOffload(enabled))
                    },
                    onToggleStartupAutoPlay = settingsController::setStartupAutoPlay,
                    onToggleSavePlayTime = settingsController::setSavePlayTime,
                    onToggleAutoSkipFailed = settingsController::setAutoSkipFailedTrack,
                    onAppVolumeChange = settingsController::setAppVolume,
                    onSelectSourceNameType = settingsController::setSourceNameType,
                    onToggleCoverColors = settingsController::setCoverColorsEnabled,
                    onToggleShareBackground = settingsController::setShareBackground,
                    onSelectBackgroundMode = settingsController::setBackgroundMode,
                    onStaticBlurChange = settingsController::setStaticBlurStrength,
                    onToggleKeepScreenOnLyrics = settingsController::setKeepScreenOnLyrics,
                    onToggleSoundEffect = soundEffectController::setEnabled,
                    onSelectSoundEffectPreset = soundEffectController::selectPreset,
                    onSoundEffectStrengthChange = soundEffectController::setStrength,
                    onToggleSoundEffectAdaptive = soundEffectController::setSmartAdaptive,
                    onSoundEffectCustomParamsChange = soundEffectController::setCustomParams,
                    onSelectScreenType = settingsController::setScreenType,
                    onSelectAppearanceMode = settingsController::setAppearanceMode,
                    onSelectLanguage = settingsController::setLanguage,
                    onSelectCacheLimitMb = settingsController::setCacheLimitMb,
                    onClearPlaybackCache = settingsController::clearPlaybackCache,
                    onConsumeTileLaunchTarget = { tileLaunchTarget = null },
                )
            }

            val phase5State = WearPhase5State(sync = syncState)
            val phase5Callbacks = remember(syncController) {
                WearPhase5Callbacks(
                    onSelectTarget = syncController::setTarget,
                    onCycleChannel = syncController::cycleChannel,
                    onToggleStrategy = syncController::toggleSyncStrategy,
                    onStartLanScan = syncController::startLanScan,
                    onSelectPeer = syncController::selectDiscoveredPeer,
                    onUpdateHostPort = syncController::updateLanEndpoint,
                    onUpdatePairingCode = syncController::updatePairingCode,
                    onConnectAndVerify = syncController::connectAndVerify,
                    onConnectLanAndVerify = syncController::connectLanAndVerify,
                    onPullSync = syncController::pullFromPhone,
                    onPushSync = syncController::pushToPhone,
                    onRefreshOfflineCatalog = syncController::fetchPhoneOfflineCatalog,
                    onPullOfflineTrack = syncController::pullOfflineTrack,
                    onRemotePlaybackAction = syncController::dispatchRemoteAction,
                    onSetRemoteVolume = syncController::setRemoteVolume,
                )
            }

            CompositionLocalProvider(
                LocalWearPlaybackPositionFlow provides (if (syncState.target == PlaybackTarget.Phone) null else player.positionMs),
            ) {
                WearMusicApp(
                playback = playback,
                onPlaybackAction = { action ->
                    if (action == WearPlaybackAction.Next || action == WearPlaybackAction.Previous ||
                        action is WearPlaybackAction.PlayQueueItem
                    ) onlinePlayJob?.cancel()
                    player.dispatch(action)
                },
                localLibrary = library,
                onRefreshLibrary = ::refreshLibrary,
                onRequestLibraryAccess = { requestStoragePermission.launch(audioPermission) },
                onPlayLocalTracks = { tracks, index, shuffle ->
                    index in tracks.indices && playOnWatch(tracks.map(WearLocalTrack::toMediaItem), index, shuffle)
                },
                onAddPlayNext = { track -> player.addPlayNext(track.toMediaItem()) },
                playlistState = playlistState,
                playlistCallbacks = playlistCallbacks,
                phase3State = phase3State,
                phase3Callbacks = phase3Callbacks,
                phase4State = phase4State,
                phase4Callbacks = phase4Callbacks,
                phase5State = phase5State,
                phase5Callbacks = phase5Callbacks,
                lastBackupResult = lastBackupResult,
                storageRoots = storageRoots,
                hasAllFilesAccess = hasAllFilesAccess,
                canWriteSharedFiles = canWriteSharedFiles,
                    onRequestSharedWrite = { launchAllFilesAccessSettings(write = true) },
                    onRequestAllFilesAccess = { launchAllFilesAccessSettings() },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra(LxWearTileService.EXTRA_TILE_TARGET)?.let { target ->
            tileLaunchTarget = target
        }
    }

    private fun playOnWatch(items: List<MediaItem>, index: Int, shuffle: Boolean = false): Boolean {
        onlinePlayJob?.cancel()
        if (!player.playItems(items, index, shuffle)) return false
        if (syncController.uiState.value.target == PlaybackTarget.Phone) syncController.setTarget(PlaybackTarget.Watch)
        return true
    }

    private fun playMusicInfoList(songs: List<MusicInfo>, startIndex: Int, recordTrial: Boolean): Boolean {
        if (startIndex !in songs.indices) return false
        val queue = buildWearQueue(songs, startIndex) ?: return false
        val accepted = playOnWatch(queue.items, queue.index)
        if (accepted && recordTrial) recordTrialPlay(songs[startIndex])
        return accepted
    }

    private fun recordTrialPlay(song: MusicInfo) {
        libraryController.recordTrialPlay(song, settingsController.uiState.value.trialSongsAtTop)
    }

    private fun playOnlineSongsAsync(
        songs: List<MusicInfo>,
        startIndex: Int,
        recordTrial: Boolean = false,
        useTrialQueue: Boolean = false,
    ) {
        val target = songs.getOrNull(startIndex) ?: return
        val currentState = player.state.value
        val currentIdx = currentState.currentQueueIndex
        if (!useTrialQueue &&
            currentState.isReady &&
            currentState.currentMediaId == target.id &&
            currentIdx != null &&
            currentIdx in currentState.queue.indices
        ) {
            onlinePlayJob?.cancel()
            player.dispatch(WearPlaybackAction.PlayQueueItem(currentIdx))
            if (syncController.uiState.value.target == PlaybackTarget.Phone) {
                syncController.setTarget(PlaybackTarget.Watch)
            }
            openNowPlaying = true
            return
        }
        onlinePlayJob?.cancel()
        onlinePlayJob = submitSong(target, songs, startIndex, recordTrial, useTrialQueue)
    }

    private fun addOnlinePlayNextAsync(song: MusicInfo) {
        submitSong(song)
    }

    private fun submitSong(
        song: MusicInfo,
        songs: List<MusicInfo>? = null,
        startIndex: Int = 0,
        recordTrial: Boolean = false,
        useTrialQueue: Boolean = false,
    ) = lifecycleScope.launch {
        val playNext = songs == null
        if (!playNext && !song.isLocal) Toast.makeText(this@WearActivity, R.string.loading, Toast.LENGTH_SHORT).show()
        val resolved = try {
            withTimeoutOrNull(45_000L) { streams.resolveSong(song) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("WearUserApi", "Playback resolution failed: ${e.javaClass.simpleName}")
            null
        }
        ensureActive()
        if (resolved == WearResolveUrlResult.NoCustomSource) {
            needsCustomSourcePrompt = true
            return@launch
        }
        if (resolved is WearResolveUrlResult.Resolved &&
            withTimeoutOrNull(3_000L) { player.state.first { it.isReady } } != null
        ) {
            val item = resolved.queueItemFor(song)
            val accepted = if (songs == null) {
                player.addPlayNext(item)
            } else {
                val atTop = settingsController.uiState.value.trialSongsAtTop
                val source = if (useTrialQueue) libraryController.trialQueue(song, atTop) else songs
                val index = if (!useTrialQueue) startIndex else if (atTop) 0 else source.lastIndex
                val queue = buildWearQueue(source, index, item)
                queue != null && player.playItems(queue.items, queue.index)
            }
            if (accepted) {
                if (recordTrial) recordTrialPlay(song)
                onlineSongs = onlineSongs + (item.mediaId to (item.onlineSong() ?: song))
                if (!playNext) {
                    if (syncController.uiState.value.target == PlaybackTarget.Phone) {
                        syncController.setTarget(PlaybackTarget.Watch)
                    }
                    openNowPlaying = true
                }
                return@launch
            }
        }
        Toast.makeText(this@WearActivity, R.string.playback_failed, Toast.LENGTH_SHORT).show()
    }

    private fun startSourceSwitch(song: MusicInfo) {
        sourceSwitchJob?.cancel()
        sourceSwitchOrigin = song
        sourceSwitchAlternatives = emptyList()
        sourceSwitchLoading = true
        sourceSwitchJob = lifecycleScope.launch {
            sourceSwitchAlternatives = try {
                userApiController.findAlternativeSources(song)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.w("WearUserApi", "Alternative source search failed", error)
                emptyList()
            } finally {
                sourceSwitchLoading = false
            }
        }
    }

    override fun onResume() {
        super.onResume()
        CrashActivity.showPending(this)
    }

    override fun onStart() {
        super.onStart()
        // Prioritize media controller binding so playback state & cover paint on frame 1.
        player.connect()
        if (syncController.uiState.value.target == PlaybackTarget.Phone) {
            syncController.startRemotePolling()
        }
        // Defer non-critical disk/network maintenance slightly so first-frame rendering has zero I/O contention.
        deferredStartupJob?.cancel()
        deferredStartupJob = lifecycleScope.launch {
            delay(260L)
            refreshStorageAccess()
            refreshLibrary()
            downloadController.refreshDownloadedFiles()
            settingsController.refreshCacheUsage()
            updates.onForeground(lifecycleScope, ReleaseTarget.Wear, BuildConfig.VERSION_CODE.toLong())
        }
    }

    override fun onStop() {
        deferredStartupJob?.cancel()
        storageAccessLoad?.cancel()
        libraryLoad?.cancel()
        onlinePlayJob?.cancel()
        sourceSwitchJob?.cancel()
        syncController.stopLanScan()
        syncController.stopRemotePolling()
        player.disconnect()
        super.onStop()
    }

    private fun refreshStorageAccess() {
        storageAccessLoad?.cancel()
        storageAccessLoad = lifecycleScope.launch {
            val (allFiles, canWrite, roots) = withContext(Dispatchers.IO) {
                Triple(
                    fileRepository.hasAllFilesAccess(),
                    fileRepository.hasAllFilesAccess(write = true),
                    fileRepository.roots(),
                )
            }
            hasAllFilesAccess = allFiles
            canWriteSharedFiles = canWrite
            storageRoots = roots
        }
    }

    private fun launchAllFilesAccessSettings(write: Boolean = false) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            requestStoragePermission.launch(if (write) Manifest.permission.WRITE_EXTERNAL_STORAGE else audioPermission)
            return
        }
        val pkgUri = Uri.fromParts("package", packageName, null)
        val intents = listOf(
            Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, pkgUri),
            Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION),
        )
        for (intent in intents) {
            try {
                requestAllFiles.launch(intent)
                return
            } catch (_: ActivityNotFoundException) {
                // Watch OEM builds may omit the system all-files settings activity; stay in app-dir fallback.
            }
        }
        Log.i("WearFilePicker", "All-files access settings activity unavailable on this watch")
    }

    private fun refreshLibrary() {
        libraryLoad?.cancel()
        if (checkSelfPermission(audioPermission) != PackageManager.PERMISSION_GRANTED) {
            library = WearLocalLibraryState.PermissionRequired
            return
        }
        library = WearLocalLibraryState.Loading
        libraryLoad = lifecycleScope.launch {
            library = try {
                WearLocalLibraryState.Loaded(readWearLocalMusic(contentResolver))
            } catch (error: CancellationException) {
                throw error
            } catch (error: SecurityException) {
                WearLocalLibraryState.PermissionRequired
            } catch (error: Exception) {
                Log.w("WearLibrary", "Local music query failed", error)
                WearLocalLibraryState.ReadFailed
            }
        }
    }
}
