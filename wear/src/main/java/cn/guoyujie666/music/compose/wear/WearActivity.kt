package cn.guoyujie666.music.compose.wear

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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.MusicInfoMetaOnline
import cn.guoyujie666.music.compose.wear.comment.WearCommentController
import cn.guoyujie666.music.compose.wear.discover.WearDiscoverController
import cn.guoyujie666.music.compose.wear.discover.parseSongListInput
import cn.guoyujie666.music.compose.wear.download.WearDownloadController
import cn.guoyujie666.music.compose.wear.download.WearEnqueueDownloadResult
import cn.guoyujie666.music.compose.wear.filepicker.WearFileRepository
import cn.guoyujie666.music.compose.wear.filepicker.WearStorageRoot
import cn.guoyujie666.music.compose.wear.library.WearBackupActionResult
import cn.guoyujie666.music.compose.wear.library.WearLibraryController
import cn.guoyujie666.music.compose.wear.library.artworkUriOrNull
import cn.guoyujie666.music.compose.wear.library.toLocalMusicInfoFallback
import cn.guoyujie666.music.compose.wear.library.toMusicInfo
import cn.guoyujie666.music.compose.wear.library.toPlayableMediaItem
import cn.guoyujie666.music.compose.wear.lyrics.WearLyricsController
import cn.guoyujie666.music.compose.wear.settings.WearSettingsController
import cn.guoyujie666.music.compose.wear.settings.WearUpdateChecker
import cn.guoyujie666.music.compose.wear.sync.WearSyncController
import cn.guoyujie666.music.compose.wear.sync.lyricSong
import cn.guoyujie666.music.compose.wear.system.LxWearTileService
import cn.guoyujie666.music.compose.wear.userapi.WearResolveUrlResult
import cn.guoyujie666.music.compose.wear.userapi.WearUserApiController
import cn.guoyujie666.music.compose.wearsync.PlaybackTarget
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

@AndroidEntryPoint
class WearActivity : ComponentActivity() {
    @Inject internal lateinit var libraryController: WearLibraryController
    @Inject internal lateinit var userApiController: WearUserApiController
    @Inject internal lateinit var discoverController: WearDiscoverController
    @Inject internal lateinit var lyricsController: WearLyricsController
    @Inject internal lateinit var commentController: WearCommentController
    @Inject internal lateinit var downloadController: WearDownloadController
    @Inject internal lateinit var updateChecker: WearUpdateChecker
    @Inject internal lateinit var settingsController: WearSettingsController
    @Inject internal lateinit var syncController: WearSyncController

    private lateinit var player: WearPlayerConnection
    private lateinit var fileRepository: WearFileRepository
    private var library by mutableStateOf<WearLocalLibraryState>(WearLocalLibraryState.PermissionRequired)
    private var storageRoots by mutableStateOf<List<WearStorageRoot>>(emptyList())
    private var hasAllFilesAccess by mutableStateOf(false)
    private var lastBackupResult by mutableStateOf<WearBackupActionResult?>(null)
    private var onlineSongs by mutableStateOf<Map<String, MusicInfo>>(emptyMap())
    private var sourceSwitchOrigin by mutableStateOf<MusicInfo?>(null)
    private var sourceSwitchAlternatives by mutableStateOf<List<MusicInfo>>(emptyList())
    private var sourceSwitchLoading by mutableStateOf(false)
    private var needsCustomSourcePrompt by mutableStateOf(false)
    private var openNowPlaying by mutableStateOf(false)
    private var tileLaunchTarget by mutableStateOf<String?>(null)
    private var libraryLoad: Job? = null
    private var onlinePlayJob: Job? = null
    private var sourceSwitchJob: Job? = null
    private val audioPermission = wearAudioReadPermission(Build.VERSION.SDK_INT)

    private val requestAudio = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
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
        refreshStorageAccess()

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
            val syncState by syncController.uiState.collectAsStateWithLifecycle()

            val knownOnlineSongs = remember(onlineSongs, playback.currentOnlineSong) {
                val restored = playback.currentOnlineSong
                if (restored != null && restored.id !in onlineSongs) onlineSongs + (restored.id to restored)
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

            // Cover lookup is independent of stream resolution, including phone-proxied playback.
            val currentSong = playback.currentMediaId?.let { knownOnlineSongs[it] }
            LaunchedEffect(currentSong) {
                val song = currentSong ?: return@LaunchedEffect
                val meta = song.meta as? MusicInfoMetaOnline ?: return@LaunchedEffect
                if (song.isLocal || onlineCoverUrl(meta.picUrl) != null) return@LaunchedEffect
                val cover = userApiController.resolveArtwork(song) ?: return@LaunchedEffect
                ensureActive()
                if (knownOnlineSongs[song.id] == song) {
                    onlineSongs = onlineSongs + (song.id to song.copy(meta = meta.copy(picUrl = cover)))
                }
            }
            val decoratedPlayback = remember(playback.currentTrack, playback.queue, knownOnlineSongs) {
                fun decorate(track: WearTrack): WearTrack {
                    val song = track.mediaId?.let { knownOnlineSongs[it] } ?: return track
                    if (song.isLocal) return track
                    return track.copy(artworkUri = onlineCoverUrl(song.meta.picUrl))
                }
                playback.currentTrack?.let(::decorate) to playback.queue.map(::decorate)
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
                        song.toPlayableMediaItem()?.let(player::addPlayNext) ?: false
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
                    onSelectCommentSong = commentController::selectSong,
                    onRefreshComments = commentController::refresh,
                    onLoadMoreComments = commentController::loadMore,
                    onRetryComments = commentController::retry,
                    onStartSourceSwitch = ::startSourceSwitch,
                    onSelectAlternativeSource = { alt -> playOnlineSongsAsync(listOf(alt), 0) },
                    onPlayTrialSong = { songs, index -> playOnlineSongsAsync(songs, index, recordTrial = true) },
                    onPlayOnlineSongs = { songs, index -> playOnlineSongsAsync(songs, index) },
                    onAddOnlinePlayNext = ::addOnlinePlayNextAsync,
                )
            }

            val phase4State = WearPhase4State(
                downloads = downloadsState,
                settings = settingsState,
                tileLaunchTarget = tileLaunchTarget,
            )

            val phase4Callbacks = remember(downloadController, settingsController, player) {
                WearPhase4Callbacks(
                    checkUpdates = updateChecker::check,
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
                        index in files.indices && player.playItems(files.map { it.toMediaItem() }, index, shuffle = false)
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
                    onSelectSourceNameType = settingsController::setSourceNameType,
                    onToggleCoverColors = settingsController::setCoverColorsEnabled,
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

            WearMusicApp(
                playback = playback.copy(currentTrack = decoratedPlayback.first, queue = decoratedPlayback.second),
                onPlaybackAction = player::dispatch,
                localLibrary = library,
                onRefreshLibrary = ::refreshLibrary,
                onRequestLibraryAccess = { requestAudio.launch(audioPermission) },
                onPlayLocalTracks = { tracks, index, shuffle ->
                    index in tracks.indices && player.playItems(tracks.map(WearLocalTrack::toMediaItem), index, shuffle)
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
                onRequestAllFilesAccess = ::launchAllFilesAccessSettings,
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra(LxWearTileService.EXTRA_TILE_TARGET)?.let { target ->
            tileLaunchTarget = target
        }
    }

    private fun playMusicInfoList(songs: List<MusicInfo>, startIndex: Int, recordTrial: Boolean): Boolean {
        if (startIndex !in songs.indices) return false
        val targetId = songs[startIndex].id
        val playable = songs.mapNotNull { song -> song.toPlayableMediaItem()?.let { song.id to it } }
        if (playable.isEmpty()) return false
        val mappedIndex = playable.indexOfFirst { it.first == targetId }
        if (mappedIndex < 0) return false
        val accepted = player.playItems(playable.map { it.second }, mappedIndex, shuffle = false)
        if (accepted && recordTrial) recordTrialPlay(songs[startIndex])
        return accepted
    }

    private fun recordTrialPlay(song: MusicInfo) {
        libraryController.recordTrialPlay(song, settingsController.uiState.value.trialSongsAtTop)
    }

    private fun playOnlineSongsAsync(songs: List<MusicInfo>, startIndex: Int, recordTrial: Boolean = false) {
        val target = songs.getOrNull(startIndex) ?: return
        onlinePlayJob?.cancel()
        onlinePlayJob = submitSong(target, playNext = false, recordTrial = recordTrial)
    }

    private fun addOnlinePlayNextAsync(song: MusicInfo) {
        submitSong(song, playNext = true)
    }

    private fun submitSong(song: MusicInfo, playNext: Boolean, recordTrial: Boolean = false) = lifecycleScope.launch {
        if (!playNext && !song.isLocal) Toast.makeText(this@WearActivity, R.string.loading, Toast.LENGTH_SHORT).show()
        val resolved = try {
            withTimeoutOrNull(45_000L) { resolveSong(song) }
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
            val item = resolved.mediaItem.withOnlineSong(resolved.resolvedSong)
            val accepted = if (playNext) player.addPlayNext(item) else player.playItems(listOf(item), 0)
            if (accepted) {
                if (recordTrial) recordTrialPlay(song)
                onlineSongs = onlineSongs + (item.mediaId to resolved.resolvedSong)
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

    private suspend fun resolveSong(song: MusicInfo): WearResolveUrlResult {
        val quality = settingsController.uiState.value.playQuality
        if (song.isLocal) return userApiController.resolvePlayableItem(song, quality)
        // A phone-generated stream URL may only work on the phone's network.
        val local = try {
            withTimeoutOrNull(30_000L) { userApiController.resolvePlayableItem(song, quality) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (local is WearResolveUrlResult.Resolved) return local
        val proxy = withTimeoutOrNull(8_000L) { syncController.tryProxyResolveUrl(song, quality) }
        val url = proxy?.url
        if (proxy?.ok == true && !url.isNullOrBlank() && Uri.parse(url).scheme in setOf("http", "https")) {
            val actual = proxy.resolvedSong ?: song
            return WearResolveUrlResult.Resolved(buildOnlineMediaItem(actual, url), actual, actual.source != song.source)
        }
        return local ?: WearResolveUrlResult.Failed("No playable stream")
    }

    private fun buildOnlineMediaItem(song: MusicInfo, resolvedUrl: String): MediaItem {
        val artwork = song.artworkUriOrNull()?.let(Uri::parse)
        return MediaItem.Builder()
            .setMediaId(song.id)
            .setUri(Uri.parse(resolvedUrl))
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(song.name)
                    .setArtist(song.singer)
                    .setAlbumTitle(song.meta.albumName)
                    .apply { if (artwork != null) setArtworkUri(artwork) }
                    .build(),
            )
            .build()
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

    override fun onStart() {
        super.onStart()
        player.connect()
        refreshLibrary()
        refreshStorageAccess()
        downloadController.refreshDownloadedFiles()
        settingsController.refreshCacheUsage()
        if (syncController.uiState.value.target == PlaybackTarget.Phone) {
            syncController.startRemotePolling()
        }
    }

    override fun onStop() {
        libraryLoad?.cancel()
        onlinePlayJob?.cancel()
        sourceSwitchJob?.cancel()
        syncController.stopLanScan()
        syncController.stopRemotePolling()
        player.disconnect()
        super.onStop()
    }

    private fun refreshStorageAccess() {
        hasAllFilesAccess = fileRepository.hasAllFilesAccess()
        storageRoots = fileRepository.roots()
    }

    private fun launchAllFilesAccessSettings() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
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
