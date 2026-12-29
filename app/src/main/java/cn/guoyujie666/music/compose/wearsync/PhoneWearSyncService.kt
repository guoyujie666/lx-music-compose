package cn.guoyujie666.music.compose.wearsync

import android.content.Context
import android.os.Build
import androidx.lifecycle.ViewModel
import cn.guoyujie666.music.compose.core.model.KnownQualities
import cn.guoyujie666.music.compose.core.model.ListIds
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.MusicInfoMetaOnline
import cn.guoyujie666.music.compose.core.music.SourceRegistry
import cn.guoyujie666.music.compose.core.player.PlayerController
import cn.guoyujie666.music.compose.core.setting.SettingsManager
import cn.guoyujie666.music.compose.core.songlist.SongListManager
import cn.guoyujie666.music.compose.core.storage.StandardMusicStorage
import cn.guoyujie666.music.compose.core.storage.StoredAudioEntry
import cn.guoyujie666.music.compose.core.userapi.UserApiManager
import cn.guoyujie666.music.compose.core.userapi.UserApiSourceBridge
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class PhoneWearSyncUiState(
    val lanEnabled: Boolean = false,
    val lanHost: String = "",
    val lanPort: Int = WearSyncCodec.DEFAULT_LAN_PORT,
    val pairingCode: String = "",
    val dataLayerReady: Boolean = false,
    val preferredChannel: WearTransportKind = WearTransportKind.Auto,
    val syncStrategy: SyncMergeStrategy = SyncMergeStrategy.Merge,
    val offlineAudioCount: Int = 0,
    val customSourceCount: Int = 0,
    val lastEvent: String = "",
)

/**
 * Phone-side Wear OS companion service bridging:
 * - Remote playback state & controls ([PlayerController])
 * - Bi-directional playlist, favorite, settings & user-imported custom JS script sync
 * - Proxy `musicUrl` resolution (strictly via user's custom JS source)
 * - Chunked offline audio transfer over LAN (zero-GMS) or Wear Data Layer (GMS)
 */
@Singleton
class PhoneWearSyncManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val playerController: PlayerController,
    private val songListManager: SongListManager,
    private val userApiManager: UserApiManager,
    private val sourceRegistry: SourceRegistry,
    private val settingsManager: SettingsManager,
) : WearSyncServerHandler {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val scriptsPrefs = context.getSharedPreferences("lx_user_api_scripts", Context.MODE_PRIVATE)
    private val lanServer = LanCompanionServer(handler = this)
    private val nsdDiscovery = LanNsdDiscovery(context)
    private val dataLayerBridge = WearDataLayerServerBridge(context, scope, this)

    private val _uiState = MutableStateFlow(
        PhoneWearSyncUiState(
            pairingCode = lanServer.pairingCode,
            customSourceCount = userApiManager.apiList.value.size,
        ),
    )
    val uiState: StateFlow<PhoneWearSyncUiState> = _uiState.asStateFlow()

    fun startDataLayer() {
        dataLayerBridge.start { ready ->
            _uiState.update { it.copy(dataLayerReady = ready) }
        }
    }

    fun setLanCompanionEnabled(enabled: Boolean) {
        if (enabled) {
            val host = findLocalIpv4Address()
            if (host == "127.0.0.1") {
                _uiState.update { it.copy(lastEvent = "未获取到局域网地址，请连接 Wi-Fi 后重试") }
                return
            }
            val portResult = lanServer.start(WearSyncCodec.DEFAULT_LAN_PORT).recoverCatching { failure ->
                if (failure !is java.net.BindException) throw failure
                lanServer.start(0).getOrThrow()
            }
            portResult.onSuccess { port ->
                if (_uiState.value.preferredChannel == WearTransportKind.DataLayer) {
                    setPreferredChannel(WearTransportKind.Auto)
                }
                nsdDiscovery.registerService("LX-Music-${Build.MODEL.take(12)}", port)
                _uiState.update {
                    it.copy(
                        lanEnabled = true,
                        lanHost = host,
                        lanPort = port,
                        pairingCode = lanServer.pairingCode,
                        lastEvent = "局域网配对服务已启动 ($host:$port)",
                    )
                }
            }.onFailure { err ->
                _uiState.update { it.copy(lanEnabled = false, lastEvent = "启动失败：${err.message}") }
            }
        } else {
            nsdDiscovery.unregisterService()
            lanServer.stop()
            _uiState.update { it.copy(lanEnabled = false, lastEvent = "局域网服务已停止") }
        }
    }

    fun refreshPairingCode() {
        val next = lanServer.regeneratePairingCode()
        _uiState.update { it.copy(pairingCode = next, lastEvent = "已刷新 6 位配对码") }
    }

    fun setPreferredChannel(channel: WearTransportKind) {
        if (channel == _uiState.value.preferredChannel) return
        _uiState.update { it.copy(preferredChannel = channel) }
        if (channel == WearTransportKind.Lan) {
            dataLayerBridge.stop()
            _uiState.update { it.copy(dataLayerReady = false) }
        } else if (!_uiState.value.dataLayerReady) {
            startDataLayer()
        }
        if (channel == WearTransportKind.DataLayer && _uiState.value.lanEnabled) {
            setLanCompanionEnabled(false)
        }
    }

    fun setSyncStrategy(strategy: SyncMergeStrategy) {
        _uiState.update { it.copy(syncStrategy = strategy) }
    }

    private var inventoryJob: kotlinx.coroutines.Job? = null

    @Synchronized
    fun refreshInventory() {
        if (inventoryJob?.isActive == true) return
        inventoryJob = scope.launch {
            val offlineCount = scanOfflineFiles().size
            val host = findLocalIpv4Address()
            _uiState.update {
                it.copy(
                    lanHost = host,
                    offlineAudioCount = offlineCount,
                    customSourceCount = userApiManager.apiList.value.size,
                )
            }
        }
    }

    override fun deviceName(): String = Build.MODEL?.takeIf(String::isNotBlank) ?: "LX Music Phone"

    override suspend fun currentPlaybackState(): RemotePlaybackState = withContext(Dispatchers.Main.immediate) {
        val songId = playerController.currentMusicInfo.value?.musicInfo?.id
        val loved = songId != null && withContext(Dispatchers.IO) {
            songListManager.containsSong(ListIds.LOVE, songId)
        }
        // Read the track and Media3 clock together after the playlist lookup.
        val current = playerController.currentMusicInfo.value?.musicInfo
        val progress = playerController.progress.value
        val artwork = playerController.albumArt.value
            ?: (current?.meta as? MusicInfoMetaOnline)?.picUrl
        RemotePlaybackState(
            currentTrack = current?.let {
                RemoteTrackSnapshot(
                    mediaId = it.id,
                    title = it.name,
                    artist = it.singer,
                    artworkUri = artwork,
                    source = it.source,
                    lyricId = (it.meta as? MusicInfoMetaOnline)?.let { meta ->
                        meta.extra["hash"] ?: meta.extra["copyrightId"] ?: meta.songId
                    }.orEmpty(),
                )
            },
            isPlaying = playerController.isPlaying.value,
            positionMs = playerController.lyricPlaybackPosition(),
            playbackSpeed = playerController.lyricPlaybackSpeed(),
            durationMs = progress.maxPlayTime,
            volumePercent = (playerController.volume.value * 100f).roundToInt().coerceIn(0, 100),
            isLoved = loved && current?.id == songId,
            queuePreview = playerController.watchQueuePreview().map {
                RemoteTrackSnapshot(mediaId = it.id, title = it.name, artist = it.singer, source = it.source)
            },
            updatedAtMs = System.currentTimeMillis(),
        )
    }

    override suspend fun handleCommand(command: RemoteControlCommand): RemotePlaybackState {
        withContext(Dispatchers.Main.immediate) {
            when (command.action) {
                RemoteControlCommand.ACTION_TOGGLE_PLAY -> playerController.togglePlay()
                RemoteControlCommand.ACTION_PREVIOUS -> playerController.playPrev(isAuto = false)
                RemoteControlCommand.ACTION_NEXT -> playerController.playNext(isAuto = false)
                RemoteControlCommand.ACTION_SEEK_TO -> playerController.seekTo(command.longArg.coerceAtLeast(0L))
                RemoteControlCommand.ACTION_SET_VOLUME -> {
                    playerController.setVolume((command.intArg.coerceIn(0, 100) / 100f))
                }
                RemoteControlCommand.ACTION_TOGGLE_LOVE -> {
                    val cur = playerController.currentMusicInfo.value?.musicInfo
                    if (cur != null) {
                        if (songListManager.containsSong(ListIds.LOVE, cur.id)) {
                            songListManager.removeSong(ListIds.LOVE, cur.id)
                        } else {
                            songListManager.addSong(ListIds.LOVE, cur)
                        }
                    }
                }
            }
        }
        _uiState.update { it.copy(lastEvent = "已执行手表遥控：${command.action}") }
        return currentPlaybackState()
    }

    override suspend fun buildSyncBundle(strategy: SyncMergeStrategy): SyncBundlePayload {
        // The phone's trial list belongs to PlayerController, not the user playlist store.
        val defaultSongs = withContext(Dispatchers.Main) { playerController.getDefaultList() }
        val loveSongs = songListManager.getSongs(ListIds.LOVE)
        val userLists = songListManager.lists.value.map { list ->
            SyncPlaylistMeta(
                id = list.id,
                name = list.name,
                source = list.source,
                sourceListId = list.sourceListId,
            )
        }
        val userSongs = userLists.associate { meta -> meta.id to songListManager.getSongs(meta.id) }
        val scripts = userApiManager.apiList.value.mapNotNull { info ->
            val content = scriptsPrefs.getString(info.id, null)?.takeIf(String::isNotBlank)
                ?: return@mapNotNull null
            UserApiSyncScript(info = info, scriptContent = content)
        }
        val setting = runCatching { settingsManager.getSettings() }.getOrNull()
        _uiState.update { it.copy(lastEvent = "已向手表下发歌单与 ${scripts.size} 个自定义音源") }
        return SyncBundlePayload(
            strategy = strategy,
            defaultList = defaultSongs,
            loveList = loveSongs,
            userLists = userLists,
            userListSongs = userSongs,
            customScripts = scripts,
            playQuality = setting?.playQuality,
            sourceNameType = setting?.sourceNameType,
            generatedAtMs = System.currentTimeMillis(),
        )
    }

    override suspend fun applyIncomingSyncBundle(bundle: SyncBundlePayload): Boolean {
        val overwrite = bundle.strategy == SyncMergeStrategy.Overwrite
        withContext(Dispatchers.Main) {
            if (overwrite) playerController.replaceDefaultList(bundle.defaultList)
            else playerController.addToDefaultList(bundle.defaultList)
        }
        if (overwrite) {
            songListManager.setSongs(ListIds.LOVE, bundle.loveList)
        } else {
            bundle.loveList.forEach { songListManager.addSong(ListIds.LOVE, it) }
        }
        bundle.userLists.forEach { meta ->
            val incomingSongs = bundle.userListSongs[meta.id].orEmpty()
            val existing = songListManager.lists.value.firstOrNull { it.id == meta.id }
            if (existing == null) {
                songListManager.importList(meta.id, meta.name, incomingSongs)
            } else if (overwrite) {
                songListManager.setSongs(meta.id, incomingSongs)
            } else {
                incomingSongs.forEach { songListManager.addSong(meta.id, it) }
            }
        }
        bundle.customScripts.forEach { script ->
            if (userApiManager.apiList.value.none { it.id == script.info.id }) {
                userApiManager.importApi(script.scriptContent, script.info)
            }
        }
        refreshInventory()
        _uiState.update { it.copy(lastEvent = "已接收手表同步数据（${bundle.strategy.name}）") }
        return true
    }

    override suspend fun resolveProxyUrl(request: ProxyUrlRequest): ProxyUrlResponse {
        // Strictly resolve exclusively via user-imported custom JS source bridge (no built-in sources).
        val bridge = sourceRegistry.getAllSources().filterIsInstance<UserApiSourceBridge>().firstOrNull()
            ?: return ProxyUrlResponse(ok = false, reason = "Phone has no active custom JS source")
        val candidates = if (request.exactQuality) {
            val supported = bridge.apiInfo.sources?.get(request.song.source)?.qualitys
            listOf(request.quality).filter { supported.isNullOrEmpty() || it in supported }
        } else listOf(request.quality, KnownQualities._128K, KnownQualities._320K).distinct()
        for (q in candidates) {
            val url = runCatching { bridge.getMusicUrl(request.song, q).getOrNull() }.getOrNull()
            if (!url.isNullOrBlank() && (url.startsWith("http://") || url.startsWith("https://"))) {
                _uiState.update { it.copy(lastEvent = "已为手表代理解析：${request.song.name}") }
                return ProxyUrlResponse(ok = true, url = url, resolvedSong = request.song, resolvedQuality = q)
            }
        }
        return ProxyUrlResponse(ok = false, reason = "Unable to resolve playable URL on phone")
    }

    private val musicStorage = StandardMusicStorage(context)

    override suspend fun listOfflineTracks(): OfflineCatalogResponse {
        val items = scanOfflineEntries().map { entry ->
            val base = entry.displayName.substringBeforeLast('.')
            val parts = base.split(" - ", limit = 2)
            OfflineTrackDescriptor(
                id = entry.displayName,
                fileName = entry.displayName,
                title = parts.firstOrNull()?.trim().orEmpty().ifBlank { base },
                artist = parts.getOrNull(1)?.trim().orEmpty(),
                sizeBytes = entry.sizeBytes,
            )
        }
        return OfflineCatalogResponse(items)
    }

    override suspend fun findOfflineTrack(trackId: String): File? = withContext(Dispatchers.IO) {
        val entry = scanOfflineEntries().firstOrNull { it.displayName == trackId } ?: return@withContext null
        musicStorage.materializeReadableFile(entry)?.also { file ->
            _uiState.update { it.copy(lastEvent = "正在发送离线曲目：${file.name}") }
        }
    }

    private fun scanOfflineEntries(): List<StoredAudioEntry> {
        val legacyDirs = listOfNotNull(
            context.getExternalFilesDir("Music"),
            File(context.filesDir, "downloads"),
        )
        val byName = LinkedHashMap<String, StoredAudioEntry>()
        musicStorage.listStoredAudio(legacyDirs).forEach { entry ->
            byName.putIfAbsent(entry.displayName.lowercase(), entry)
        }
        // Also walk nested legacy subdirectories (e.g. Music/Downloads) for backward compatibility.
        legacyDirs
            .asSequence()
            .filter { it.exists() && it.isDirectory }
            .flatMap { it.walkTopDown() }
            .filter { it.isFile && it.length() > 0L && it.extension.lowercase() in AUDIO_EXTENSIONS }
            .forEach { file ->
                byName.putIfAbsent(
                    file.name.lowercase(),
                    StoredAudioEntry(
                        displayName = file.name,
                        locator = file.absolutePath,
                        filePath = file.absolutePath,
                        sizeBytes = file.length(),
                        lastModifiedMs = file.lastModified(),
                    ),
                )
            }
        return byName.values.take(50)
    }

    private fun scanOfflineFiles(): List<StoredAudioEntry> = scanOfflineEntries()

    companion object {
        private val AUDIO_EXTENSIONS = setOf("mp3", "flac", "m4a", "ogg", "wav", "aac", "opus")
    }
}

@HiltViewModel
class PhoneWearSyncViewModel @Inject constructor(
    private val manager: PhoneWearSyncManager,
) : ViewModel() {
    val uiState: StateFlow<PhoneWearSyncUiState> = manager.uiState

    fun toggleLanServer(enabled: Boolean) = manager.setLanCompanionEnabled(enabled)
    fun refreshPairingCode() = manager.refreshPairingCode()
    fun setPreferredChannel(channel: WearTransportKind) = manager.setPreferredChannel(channel)
    fun setSyncStrategy(strategy: SyncMergeStrategy) = manager.setSyncStrategy(strategy)
    fun refreshInventory() = manager.refreshInventory()
}
