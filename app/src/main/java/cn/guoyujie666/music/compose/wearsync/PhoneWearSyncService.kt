package cn.guoyujie666.music.compose.wearsync

import android.content.Context
import androidx.lifecycle.ViewModel
import cn.guoyujie666.music.compose.core.player.playbackFallbackQualities
import cn.guoyujie666.music.compose.core.model.ListIds
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.canonicalizeSodaAlias
import cn.guoyujie666.music.compose.core.model.isSodaSource
import cn.guoyujie666.music.compose.core.model.sodaSyncOrigin
import cn.guoyujie666.music.compose.core.model.hasUsableSodaIdentity
import cn.guoyujie666.music.compose.core.model.MusicInfoMetaOnline
import cn.guoyujie666.music.compose.core.music.SourceRegistry
import cn.guoyujie666.music.compose.core.player.PlayerController
import cn.guoyujie666.music.compose.core.setting.SettingsManager
import cn.guoyujie666.music.compose.core.songlist.SongListManager
import cn.guoyujie666.music.compose.core.userapi.UserApiManager
import cn.guoyujie666.music.compose.core.userapi.UserApiSourceBridge
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class PhoneWearSyncUiState(
    val lanEnabled: Boolean = false,
    val lanHost: String = "",
    val discoveryAddress: String = "",
    val peerConnected: Boolean = false,
    val lanPort: Int = WearSyncCodec.DEFAULT_LAN_PORT,
    val discoveredPeers: List<DiscoveredLanPeer> = emptyList(),
    val pairingPrompt: LanPairPrompt? = null,
    val pairedName: String = "",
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
 * - Chunked offline audio transfer over LAN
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
    private val pairingPrefs = context.getSharedPreferences("phone_wear_pairing", Context.MODE_PRIVATE)
    private val pairingHost = LanPairingHost(::deviceName, ::completePairing).apply { setAccepting(false) }
    private val lanServer = LanCompanionServer(handler = this,
        initialPairingCode = pairingPrefs.getString("credential", "").orEmpty(),
        pairingHost = pairingHost)
    private val nsdDiscovery = LanNsdDiscovery(context)
    private val discovery = LanPeerDiscovery(context, "phone", ::deviceName)
    private var discoveryPageActive = false
    private var discovering = false
    private var presenceJob: kotlinx.coroutines.Job? = null

    private fun completePairing(credential: String, peer: String) {
        lanServer.installCredential(credential)
        pairingPrefs.edit().putString("credential", credential).putString("peer", peer).apply()
        _uiState.update { it.copy(pairedName = peer, lastEvent = "配对成功：$peer") }
    }

    private val _uiState = MutableStateFlow(
        PhoneWearSyncUiState(
            pairedName = pairingPrefs.getString("peer", "").orEmpty(),
            customSourceCount = userApiManager.apiList.value.size,
        ),
    )
    val uiState: StateFlow<PhoneWearSyncUiState> = _uiState.asStateFlow()

    init {
        scope.launch { discovery.peers.collect { peers -> _uiState.update { it.copy(discoveredPeers = peers) } } }
        scope.launch { discovery.localAddress.collect { address -> _uiState.update { it.copy(discoveryAddress = address, lanHost = address.ifBlank { it.lanHost }) } } }
        scope.launch {
            pairingHost.prompt.collectLatest { prompt ->
                _uiState.update { it.copy(pairingPrompt = prompt) }
                while (prompt != null && pairingHost.prompt.value?.id == prompt.id) {
                    kotlinx.coroutines.delay(1000)
                    pairingHost.expire()
                }
            }
        }
    }

    fun selectPeer(peer: DiscoveredLanPeer) {
        if (!_uiState.value.lanEnabled || _uiState.value.peerConnected) return
        discovery.invite(peer)
        _uiState.update { it.copy(lastEvent = "已向 ${peer.name} 发出配对邀请") }
    }

    fun confirmPairing(id: String, accept: Boolean) = pairingHost.decide(id, accept)

    @Synchronized
    fun forgetPeer() {
        pairingHost.reset()
        lanServer.installCredential("")
        pairingPrefs.edit().remove("credential").remove("peer").apply()
        _uiState.update { it.copy(pairedName = "", peerConnected = false, lastEvent = "已解除配对") }
        reconcileDiscovery()
    }

    @Synchronized
    fun setLanCompanionEnabled(enabled: Boolean) {
        pairingPrefs.edit().putBoolean("discovery_enabled", enabled).apply()
        if (enabled) {
            if (lanServer.isRunning) { reconcileDiscovery(); return }
            val host = findLocalIpv4Address()
            val portResult = lanServer.start(WearSyncCodec.DEFAULT_LAN_PORT).recoverCatching { failure ->
                if (failure !is java.net.BindException) throw failure
                lanServer.start(0).getOrThrow()
            }
            portResult.onSuccess { port ->
                _uiState.update {
                    it.copy(
                        lanEnabled = true,
                        lanHost = host,
                        lanPort = port,
                        lastEvent = "局域网配对服务已启动",
                    )
                }
                reconcileDiscovery()
            }.onFailure { err ->
                _uiState.update { it.copy(lanEnabled = false, lastEvent = "启动失败：${err.message}") }
            }
        } else {
            pauseDiscovery()
            pairingHost.reset()
            lanServer.stop()
            _uiState.update { it.copy(lanEnabled = false, peerConnected = false, lastEvent = "局域网服务已停止") }
        }
    }

    @Synchronized
    private fun reconcileDiscovery() {
        val connected = lanServer.isPeerConnected()
        _uiState.update { it.copy(peerConnected = connected) }
        if (!discoveryPageActive || !lanServer.isRunning || connected) {
            pauseDiscovery()
            return
        }
        if (discovering) return
        discovering = true
        pairingHost.setAccepting(true)
        nsdDiscovery.registerService(deviceName(), lanServer.boundPort)
        discovery.start(lanServer.boundPort)
    }

    @Synchronized
    private fun pauseDiscovery() {
        if (!discovering) return
        discovering = false
        nsdDiscovery.unregisterService()
        discovery.stop()
        pairingHost.setAccepting(false)
        _uiState.update { it.copy(discoveredPeers = emptyList()) }
    }

    @Synchronized
    fun openDiscovery() {
        discoveryPageActive = true
        if (pairingPrefs.getBoolean("discovery_enabled", true)) setLanCompanionEnabled(true)
        reconcileDiscovery()
        if (presenceJob?.isActive != true) presenceJob = scope.launch {
            while (true) {
                reconcileDiscovery()
                kotlinx.coroutines.delay(500)
            }
        }
        refreshInventory()
    }

    @Synchronized
    fun stopDiscovery() {
        discoveryPageActive = false
        presenceJob?.cancel()
        presenceJob = null
        pauseDiscovery()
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

    override fun deviceName(): String = readLanDeviceName(context, "LX Music Phone")

    override fun onPeerDeviceName(name: String) {
        if (_uiState.value.pairedName == name) return
        pairingPrefs.edit().putString("peer", name).apply()
        _uiState.update { it.copy(pairedName = name) }
    }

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
                        if (isSodaSource(it.source)) meta.songId
                        else meta.extra["hash"] ?: meta.extra["copyrightId"] ?: meta.songId
                    }.orEmpty(),
                    sodaOrigin = it.sodaSyncOrigin(),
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
        val song = request.song.canonicalizeSodaAlias()
        val soda = isSodaSource(song.source)
        if (soda && !song.hasUsableSodaIdentity()) return ProxyUrlResponse(ok = false, reason = "Unknown Soda track identity")
        val bridge = (if (isSodaSource(song.source)) userApiManager.ensureActiveSodaBridge()
            else sourceRegistry.getAllSources().filterIsInstance<UserApiSourceBridge>().firstOrNull())
            ?: return ProxyUrlResponse(ok = false, reason = "Phone has no active custom JS source")
        val supported = bridge.declaredPlaybackQualities(song)
        if (isSodaSource(song.source) && supported.isNullOrEmpty())
            return ProxyUrlResponse(ok = false, reason = "Soda track namespace/quality not declared")
        val candidates = if (request.exactQuality) {
            listOf(request.quality).filter { bridge.supportsPlaybackQuality(song, it) }
        } else playbackFallbackQualities(request.quality, supported)
        for (q in candidates) {
            if (soda && !userApiManager.isActiveSodaBridge(bridge)) return ProxyUrlResponse(ok = false, reason = "Source changed")
            val url = try {
                bridge.getMusicUrl(song, q).getOrNull()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            if (soda && !userApiManager.isActiveSodaBridge(bridge)) return ProxyUrlResponse(ok = false, reason = "Source changed")
            if (!url.isNullOrBlank() && (url.startsWith("http://") || url.startsWith("https://"))) {
                _uiState.update { it.copy(lastEvent = "已为手表代理解析：${request.song.name}") }
                return ProxyUrlResponse(ok = true, url = url, resolvedSong = song, resolvedQuality = q)
            }
        }
        return ProxyUrlResponse(ok = false, reason = "Unable to resolve playable URL on phone")
    }

    override suspend fun listOfflineTracks(): OfflineCatalogResponse {
        val items = scanOfflineFiles().map { file ->
            val base = file.name.substringBeforeLast('.')
            val parts = base.split(" - ", limit = 2)
            OfflineTrackDescriptor(
                id = file.name,
                fileName = file.name,
                title = parts.firstOrNull()?.trim().orEmpty().ifBlank { base },
                artist = parts.getOrNull(1)?.trim().orEmpty(),
                sizeBytes = file.length(),
            )
        }
        return OfflineCatalogResponse(items)
    }

    override suspend fun findOfflineTrack(trackId: String): File? = withContext(Dispatchers.IO) {
        scanOfflineFiles().firstOrNull { it.name == trackId }?.also { file ->
            _uiState.update { it.copy(lastEvent = "正在发送离线曲目：${file.name}") }
        }
    }

    private fun scanOfflineFiles(): List<File> {
        val dirs = listOfNotNull(
            context.getExternalFilesDir("Music"),
            File(context.filesDir, "downloads"),
        )
        return dirs
            .asSequence()
            .filter { it.exists() && it.isDirectory }
            .flatMap { it.walkTopDown() }
            .filter { it.isFile && it.length() > 0L && it.extension.lowercase() in AUDIO_EXTENSIONS }
            .distinctBy { it.name }
            .take(50)
            .toList()
    }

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
    fun selectPeer(peer: DiscoveredLanPeer) = manager.selectPeer(peer)
    fun confirmPairing(id: String, accept: Boolean) = manager.confirmPairing(id, accept)
    fun forgetPeer() = manager.forgetPeer()
    fun setSyncStrategy(strategy: SyncMergeStrategy) = manager.setSyncStrategy(strategy)
    fun refreshInventory() = manager.openDiscovery()
    fun stopDiscovery() = manager.stopDiscovery()
}
