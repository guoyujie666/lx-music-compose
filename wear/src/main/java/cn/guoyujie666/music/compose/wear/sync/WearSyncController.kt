package cn.guoyujie666.music.compose.wear.sync

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.SystemClock
import android.util.Log
import cn.guoyujie666.music.compose.core.model.KnownSources
import cn.guoyujie666.music.compose.core.model.ListIds
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.isSodaSource
import cn.guoyujie666.music.compose.core.model.hasUsableSodaIdentity
import cn.guoyujie666.music.compose.core.model.canonicalizeSodaAlias
import cn.guoyujie666.music.compose.core.model.sodaSyncOrigin
import cn.guoyujie666.music.compose.core.model.MusicInfoMetaOnline
import cn.guoyujie666.music.compose.core.model.Quality
import cn.guoyujie666.music.compose.core.songlist.SongListManager
import cn.guoyujie666.music.compose.core.userapi.UserApiManager
import cn.guoyujie666.music.compose.wear.WearPlayMode
import cn.guoyujie666.music.compose.wear.WearPlaybackAction
import cn.guoyujie666.music.compose.wear.WearPlaybackState
import cn.guoyujie666.music.compose.wear.WearTrack
import cn.guoyujie666.music.compose.wear.download.WearDownloadController
import cn.guoyujie666.music.compose.wear.filepicker.WearFileRepository
import cn.guoyujie666.music.compose.wearsync.DiscoveredLanPeer
import cn.guoyujie666.music.compose.wearsync.LanNsdDiscovery
import cn.guoyujie666.music.compose.wearsync.LanPeerDiscovery
import cn.guoyujie666.music.compose.wearsync.readLanDeviceName
import cn.guoyujie666.music.compose.wearsync.LanPairKeys
import cn.guoyujie666.music.compose.wearsync.LanPairRequest
import cn.guoyujie666.music.compose.wearsync.LanPairPrompt
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import cn.guoyujie666.music.compose.wearsync.LanSyncClient
import cn.guoyujie666.music.compose.wearsync.OfflineTrackDescriptor
import cn.guoyujie666.music.compose.wearsync.PlaybackTarget
import cn.guoyujie666.music.compose.wearsync.ProxyUrlRequest
import cn.guoyujie666.music.compose.wearsync.ProxyUrlResponse
import cn.guoyujie666.music.compose.wearsync.RemoteControlCommand
import cn.guoyujie666.music.compose.wearsync.RemotePlaybackState
import cn.guoyujie666.music.compose.wearsync.RemoteTrackSnapshot
import cn.guoyujie666.music.compose.wearsync.SyncBundlePayload
import cn.guoyujie666.music.compose.wearsync.SyncMergeStrategy
import cn.guoyujie666.music.compose.wearsync.SyncPlaylistMeta
import cn.guoyujie666.music.compose.wearsync.UserApiSyncScript
import cn.guoyujie666.music.compose.wearsync.WearPeerTransport
import cn.guoyujie666.music.compose.wearsync.WearSyncCodec
import cn.guoyujie666.music.compose.wearsync.verifyWearPeer
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal data class PendingWearVolume(val id: Long, val percent: Int)

internal data class WearSyncUiState(
    val target: PlaybackTarget = PlaybackTarget.Watch,
    val connectedDeviceName: String? = null,
    val lanHost: String = "",
    val discoveryAddress: String = "",
    val lanPort: Int = WearSyncCodec.DEFAULT_LAN_PORT,
    val pairingCode: String = "",
    val discoveredPeers: List<DiscoveredLanPeer> = emptyList(),
    val pairingPrompt: LanPairPrompt? = null,
    val pairingInProgress: Boolean = false,
    val isScanningLan: Boolean = false,
    val syncStrategy: SyncMergeStrategy = SyncMergeStrategy.Merge,
    val isSyncing: Boolean = false,
    val transferProgress: Float? = null,
    val statusMessage: String? = null,
    val remotePlayback: RemotePlaybackState = RemotePlaybackState(),
    val remoteSampleTimeMs: Long? = null,
    val phoneOfflineCatalog: List<OfflineTrackDescriptor> = emptyList(),
    val isLoadingOfflineCatalog: Boolean = false,
    // Invalidate queued changes across a disconnect, endpoint change or local/remote switch.
    val remoteVolumeEpoch: Long = 0,
    val pendingRemoteVolume: PendingWearVolume? = null,
) {
    val isConnected: Boolean
        get() = connectedDeviceName != null
}

internal fun parseHostPort(raw: String, defaultPort: Int = WearSyncCodec.DEFAULT_LAN_PORT): Pair<String, Int>? {
    val cleaned = raw.trim().removePrefix("http://").removePrefix("https://").substringBefore('/')
    if (cleaned.isBlank()) return null
    val colon = cleaned.lastIndexOf(':')
    return if (colon > 0) {
        val host = cleaned.substring(0, colon).trim()
        val port = cleaned.substring(colon + 1).trim().toIntOrNull()
        if (host.isNotEmpty() && port != null && port in 1..65535) host to port else null
    } else {
        cleaned to defaultPort
    }
}

internal const val REMOTE_POLL_MS = 2_000L

internal fun RemoteTrackSnapshot.lyricSong(): MusicInfo? {
    // A phone-local file is not accessible through a watch-local URI.
    if (source.isBlank() || source == KnownSources.LOCAL || mediaId.isBlank()) return null
    val id = lyricId.ifBlank { mediaId.removePrefix("${source}_") }
    val song = MusicInfo(mediaId, title, artist, source,
        meta = MusicInfoMetaOnline(id, "", artworkUri, extra = if (isSodaSource(source)) sodaOrigin else emptyMap()))
    if (isSodaSource(source) && !song.hasUsableSodaIdentity()) return null
    return song.canonicalizeSodaAlias()
}

internal fun WearSyncUiState.withRemotePlayback(remote: RemotePlaybackState, receivedAtMs: Long): WearSyncUiState {
    // An older poll can finish after a seek command. Compare phone timestamps only with each other.
    if (remote.updatedAtMs > 0 && remote.updatedAtMs < remotePlayback.updatedAtMs) return this
    return copy(
        remotePlayback = pendingRemoteVolume?.let { remote.copy(volumePercent = it.percent) } ?: remote,
        remoteSampleTimeMs = receivedAtMs,
    )
}

internal fun RemotePlaybackState.toWearPlaybackState(sampleTimeMs: Long? = null): WearPlaybackState {
    val track = currentTrack?.let {
        WearTrack(
            title = it.title,
            artist = it.artist,
            artworkUri = it.artworkUri,
            mediaId = it.mediaId,
        )
    }
    val queue = queuePreview.mapTo(ArrayList()) {
        WearTrack(title = it.title, artist = it.artist, artworkUri = it.artworkUri, mediaId = it.mediaId)
    }
    val currentIndex = track?.let { playing ->
        val index = queue.indexOfFirst { it.mediaId == playing.mediaId && !playing.mediaId.isNullOrBlank() }
        if (index >= 0) {
            queue[index] = playing
            index
        } else {
            // Older phones send just currentTrack. Never highlight an unrelated first item.
            queue.add(0, playing)
            0
        }
    }
    return WearPlaybackState(
        currentTrack = track,
        currentOnlineSong = currentTrack?.lyricSong(),
        queue = queue,
        currentQueueIndex = currentIndex,
        isPlaying = isPlaying,
        positionMs = positionMs,
        playbackSpeed = playbackSpeed.coerceIn(0f, 2f),
        remoteSampleTimeMs = sampleTimeMs,
        durationMs = durationMs,
        canSkipPrevious = track != null,
        canSkipNext = track != null,
        isReady = true,
        currentMediaId = track?.mediaId,
        playMode = when (playMode) {
            "singleLoop" -> WearPlayMode.SingleLoop
            "random" -> WearPlayMode.Random
            "list" -> WearPlayMode.ListOrder
            "none" -> WearPlayMode.StopAfterTrack
            else -> WearPlayMode.ListLoop
        },
    )
}

@Singleton
internal class WearSyncController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val songListManager: SongListManager,
    private val userApiManager: UserApiManager,
    private val downloadController: WearDownloadController,
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val scriptsPrefs = context.getSharedPreferences("lx_user_api_scripts", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // Keep discovery lazy so cold start does not eagerly construct NSD system services.
    private val nsdDiscoveryLazy = lazy(LazyThreadSafetyMode.SYNCHRONIZED) { LanNsdDiscovery(context) }
    private val nsdDiscovery: LanNsdDiscovery get() = nsdDiscoveryLazy.value
    private var nsdPeersJob: Job? = null
    private fun localDeviceName() = readLanDeviceName(context, "LX Music Watch")
    private val udpDiscovery by lazy { LanPeerDiscovery(context, "watch", ::localDeviceName) }
    private var invitationsJob: Job? = null
    private var lanPageActive = false
    private var foreground = false
    private var presenceJob: Job? = null
    private var wifiLease: ConnectivityManager.NetworkCallback? = null
    private val connectivity by lazy { context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager }
    private var pairJob: Job? = null
    @Volatile private var pairDecision = ""
    @Volatile private var pairGeneration = 0L

    private val _uiState = MutableStateFlow(loadInitialState())
    val uiState: StateFlow<WearSyncUiState> = _uiState.asStateFlow()

    private val handshake = Mutex()

    // Bind an operation to one endpoint, even if the pairing screen changes during I/O.
    private fun WearSyncUiState.lanClient() = LanSyncClient(
        hostProvider = { lanHost },
        portProvider = { lanPort },
        pairingCodeProvider = { pairingCode },
        context = context,
        deviceNameProvider = ::localDeviceName,
    )

    private fun WearSyncUiState.samePeer(other: WearSyncUiState) =
        lanHost == other.lanHost &&
            lanPort == other.lanPort && pairingCode == other.pairingCode

    private fun WearSyncUiState.sameConnection(other: WearSyncUiState) =
        isConnected && other.isConnected && samePeer(other) &&
            connectedDeviceName == other.connectedDeviceName && remoteVolumeEpoch == other.remoteVolumeEpoch

    private fun WearSyncUiState.disconnected() = copy(
        connectedDeviceName = null, statusMessage = null,
        remotePlayback = RemotePlaybackState(), remoteSampleTimeMs = null, phoneOfflineCatalog = emptyList(),
        remoteVolumeEpoch = remoteVolumeEpoch + 1, pendingRemoteVolume = null,
    )

    private var remotePollJob: Job? = null
    private val volumeSequence = AtomicLong()
    private val volumeRequests = Channel<Unit>(Channel.CONFLATED)

    init {
        scope.launch {
            _uiState.map { it.isConnected to it.target }.distinctUntilChanged().collect {
                reconcileDiscovery()
            }
        }
        scope.launch {
            // Single in-flight SET_VOLUME; a quick crown spin replaces the queued
            // target instead of launching a burst of potentially out-of-order RPCs.
            for (signal in volumeRequests) {
                val peer = _uiState.value
                val request = peer.pendingRemoteVolume ?: continue
                if (!peer.isConnected || peer.target != PlaybackTarget.Phone) continue
                val transport = peer.lanClient()
                val current = _uiState.value
                if (current.remoteVolumeEpoch != peer.remoteVolumeEpoch ||
                    current.pendingRemoteVolume != request || !current.samePeer(peer) ||
                    current.connectedDeviceName != peer.connectedDeviceName) continue
                val remote = transport.sendCommand(
                    RemoteControlCommand(RemoteControlCommand.ACTION_SET_VOLUME, intArg = request.percent),
                ).getOrNull()
                _uiState.update {
                    if (it.remoteVolumeEpoch != peer.remoteVolumeEpoch ||
                        it.pendingRemoteVolume != request || !it.samePeer(peer) ||
                        it.connectedDeviceName != peer.connectedDeviceName) it
                    else it.copy(pendingRemoteVolume = null).let { state ->
                        if (remote == null) state else state.withRemotePlayback(remote, SystemClock.elapsedRealtime())
                    }
                }
                delay(100)
            }
        }
    }

    private fun loadInitialState(): WearSyncUiState {
        if (prefs.contains(KEY_RETIRED_CHANNEL)) prefs.edit().remove(KEY_RETIRED_CHANNEL).apply()
        val target = runCatching {
            PlaybackTarget.valueOf(prefs.getString(KEY_TARGET, PlaybackTarget.Watch.name)!!)
        }.getOrDefault(PlaybackTarget.Watch)
        val strategy = runCatching {
            SyncMergeStrategy.valueOf(prefs.getString(KEY_STRATEGY, SyncMergeStrategy.Merge.name)!!)
        }.getOrDefault(SyncMergeStrategy.Merge)
        return WearSyncUiState(
            target = target,
            syncStrategy = strategy,
            lanHost = prefs.getString(KEY_LAN_HOST, "").orEmpty().takeUnless { it == "127.0.0.1" }.orEmpty(),
            lanPort = prefs.getInt(KEY_LAN_PORT, WearSyncCodec.DEFAULT_LAN_PORT),
            pairingCode = prefs.getString(KEY_PAIR_CODE, "").orEmpty(),
        )
    }

    fun setTarget(target: PlaybackTarget) {
        prefs.edit().putString(KEY_TARGET, target.name).apply()
        _uiState.update {
            if (it.target == target) it else it.copy(
                target = target, remoteVolumeEpoch = it.remoteVolumeEpoch + 1, pendingRemoteVolume = null,
            )
        }
        if (target == PlaybackTarget.Phone) {
            startRemotePolling()
        } else {
            stopRemotePolling()
        }
    }

    fun setSyncStrategy(strategy: SyncMergeStrategy) {
        prefs.edit().putString(KEY_STRATEGY, strategy.name).apply()
        _uiState.update { it.copy(syncStrategy = strategy) }
    }

    fun toggleSyncStrategy() {
        val next = if (_uiState.value.syncStrategy == SyncMergeStrategy.Merge) {
            SyncMergeStrategy.Overwrite
        } else {
            SyncMergeStrategy.Merge
        }
        setSyncStrategy(next)
    }

    fun updateLanEndpoint(host: String, port: Int) {
        val cleanHost = host.trim()
        val safePort = port.coerceIn(1, 65535)
        prefs.edit().putString(KEY_LAN_HOST, cleanHost).putInt(KEY_LAN_PORT, safePort).apply()
        _uiState.update { it.disconnected().copy(lanHost = cleanHost, lanPort = safePort) }
    }

    fun updatePairingCode(code: String) {
        val digits = code.filter { it in '0'..'9' }.take(6)
        prefs.edit().putString(KEY_PAIR_CODE, digits).apply()
        _uiState.update { it.disconnected().copy(pairingCode = digits) }
    }

    @Synchronized
    fun startLanScan() {
        if (lanPageActive && !_uiState.value.isConnected) pauseLanDiscovery()
        lanPageActive = true
        reconcileDiscovery()
    }

    @Synchronized
    private fun reconcileDiscovery() {
        val connected = _uiState.value.isConnected
        updateWifiLease(foreground && (lanPageActive || connected || _uiState.value.target == PlaybackTarget.Phone))
        if (!foreground || !lanPageActive || connected) {
            pauseLanDiscovery()
            return
        }
        if (_uiState.value.isScanningLan) return
        if (nsdPeersJob == null) {
            nsdPeersJob = scope.launch {
                combine(udpDiscovery.peers, nsdDiscovery.peers, udpDiscovery.localAddress) { udp, nsd, address ->
                    (udp + nsd).distinctBy { it.host to it.port } to address
                }.collect { (peers, address) -> _uiState.update { if (it.isScanningLan) it.copy(discoveredPeers = peers, discoveryAddress = address) else it } }
            }
        }
        if (invitationsJob == null) {
            invitationsJob = scope.launch {
                udpDiscovery.invitation.collect { peer ->
                    if (peer != null) {
                        udpDiscovery.clearInvitation()
                        if (_uiState.value.isScanningLan) selectDiscoveredPeer(peer)
                    }
                }
            }
        }
        _uiState.update { it.copy(isScanningLan = true) }
        udpDiscovery.start(LanPeerDiscovery.PORT)
        nsdDiscovery.startDiscovery()
    }

    @Synchronized
    private fun pauseLanDiscovery() {
        if (!_uiState.value.isScanningLan) return
        if (nsdDiscoveryLazy.isInitialized()) {
            nsdDiscovery.stopDiscovery()
            udpDiscovery.stop()
        }
        _uiState.update { it.copy(isScanningLan = false, discoveredPeers = emptyList(), discoveryAddress = "") }
    }

    @Synchronized
    fun stopLanScan() {
        lanPageActive = false
        pauseLanDiscovery()
        cancelPairing()
        reconcileDiscovery()
    }

    private fun updateWifiLease(needed: Boolean) {
        val manager = connectivity ?: return
        if (needed && wifiLease == null) {
            val callback = object : ConnectivityManager.NetworkCallback() {}
            runCatching {
                manager.requestNetwork(NetworkRequest.Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                    .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(), callback)
                wifiLease = callback
            }
        } else if (!needed) {
            wifiLease?.let { runCatching { manager.unregisterNetworkCallback(it) } }
            wifiLease = null
        }
    }

    @Synchronized
    fun startPresenceMonitoring() {
        foreground = true
        reconcileDiscovery()
        if (presenceJob?.isActive == true) return
        presenceJob = scope.launch {
            var consecutiveFailures = 0
            var previous: WearSyncUiState? = null
            while (isActive) {
                handshake.withLock {
                    val peer = _uiState.value
                    // Existing remote playback polling already renews the phone lease.
                    if (previous?.sameConnection(peer) != true) consecutiveFailures = 0
                    previous = peer
                    if (peer.isConnected && peer.target != PlaybackTarget.Phone) {
                        val ping = peer.lanClient().ping()
                        val response = ping.getOrNull()
                        if (response?.ok == true) {
                            consecutiveFailures = 0
                            val name = response.deviceName
                            if (name.isNotBlank() && name != peer.connectedDeviceName) {
                                _uiState.update {
                                    if (it.sameConnection(peer)) it.copy(connectedDeviceName = name) else it
                                }
                            }
                        } else if (++consecutiveFailures >= 2) {
                            _uiState.update {
                                if (it.sameConnection(peer)) it.disconnected().copy(statusMessage = "手机连接已中断") else it
                            }
                        }
                    } else consecutiveFailures = 0
                }
                delay(3000)
            }
        }
    }

    @Synchronized
    fun stopPresenceMonitoring() {
        foreground = false
        lanPageActive = false
        pauseLanDiscovery()
        presenceJob?.cancel()
        presenceJob = null
        updateWifiLease(false)
    }

    fun disconnectLan() {
        scope.launch {
            handshake.withLock {
                val peer = _uiState.value
                setTarget(PlaybackTarget.Watch)
                _uiState.update { it.disconnected().copy(statusMessage = "已断开连接") }
                if (peer.isConnected) peer.lanClient().disconnect()
            }
        }
    }

    @Synchronized
    fun selectDiscoveredPeer(peer: DiscoveredLanPeer) {
        if (pairJob?.isActive == true || _uiState.value.isConnected) return
        val generation = ++pairGeneration
        pairDecision = ""
        _uiState.update { it.copy(pairingInProgress = true, statusMessage = null) }
        pairJob = scope.launch {
            var client: LanSyncClient? = null
            var challengeId: String? = null
            try {
                val keys = LanPairKeys()
                val start = LanSyncClient({ peer.host }, { peer.port }, { "" }, context)
                val challenge = start.beginPairing(LanPairRequest(localDeviceName(), keys.publicKey)).getOrThrow()
                challengeId = challenge.id
                val secret = keys.derive(challenge.publicKey, challenge.id)
                val sessionClient = LanSyncClient({ peer.host }, { peer.port }, { secret.confirmation }, context)
                client = sessionClient
                if (generation != pairGeneration || pairDecision == "reject") return@launch
                _uiState.update { it.copy(pairingPrompt = LanPairPrompt(challenge.id, challenge.name, secret.code)) }
                val deadline = SystemClock.elapsedRealtime() + 90_000
                var failures = 0
                while (isActive && generation == pairGeneration && SystemClock.elapsedRealtime() < deadline) {
                    val decision = pairDecision
                    val response = sessionClient.pairingStatus(challenge.id, decision)
                    if (response.isFailure && decision != "reject" && ++failures < 3) {
                        delay(1000)
                        continue
                    }
                    val status = response.getOrThrow()
                    failures = 0
                    if (decision == "reject" || status.state == "closed") error("配对已取消")
                    if (status.state == "paired" && decision == "accept") {
                        if (generation != pairGeneration) return@launch
                        prefs.edit().putString(KEY_LAN_HOST, peer.host).putInt(KEY_LAN_PORT, peer.port)
                            .putString(KEY_PAIR_CODE, secret.credential).apply()
                        _uiState.update { it.disconnected().copy(lanHost = peer.host, lanPort = peer.port,
                            pairingCode = secret.credential, pairingPrompt = null, pairingInProgress = false) }
                        connectAndVerify()
                        return@launch
                    }
                    delay(800)
                }
                error("配对超时")
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (generation == pairGeneration) _uiState.update { it.copy(statusMessage = e.message ?: "配对失败") }
            } finally {
                val finishClient = client
                val finishId = challengeId
                if (pairDecision == "reject" && finishClient != null && finishId != null) {
                    runCatching { finishClient.pairingStatus(finishId, "reject") }
                }
                if (generation == pairGeneration) _uiState.update { it.copy(pairingPrompt = null, pairingInProgress = false) }
            }
        }
    }

    fun confirmPairing(accept: Boolean) {
        if (_uiState.value.pairingPrompt == null) return
        pairDecision = if (accept) "accept" else "reject"
        _uiState.update { it.copy(pairingPrompt = if (accept) it.pairingPrompt?.copy(confirmed = true) else null) }
    }

    private fun cancelPairing() {
        if (_uiState.value.pairingInProgress) {
            pairDecision = "reject"
            _uiState.update { it.copy(pairingPrompt = null) }
        }
    }

    fun connectLanAndVerify() {
        val state = _uiState.value
        if (state.lanHost.isNotBlank() && state.pairingCode.isNotBlank()) connectAndVerify()
    }

    fun connectAndVerify() {
        scope.launch {
            _uiState.update { it.copy(isSyncing = true, statusMessage = null) }
            val transport = try {
                resolveTransport(verify = true)
            } finally {
                _uiState.update { it.copy(isSyncing = false) }
            }
            if (transport != null) refreshRemoteStateNow()
        }
    }

    fun dispatchRemoteAction(action: WearPlaybackAction) {
        val command = when (action) {
            WearPlaybackAction.TogglePlaying -> RemoteControlCommand(RemoteControlCommand.ACTION_TOGGLE_PLAY)
            WearPlaybackAction.Previous -> RemoteControlCommand(RemoteControlCommand.ACTION_PREVIOUS)
            WearPlaybackAction.Next -> RemoteControlCommand(RemoteControlCommand.ACTION_NEXT)
            WearPlaybackAction.CyclePlayMode -> RemoteControlCommand(RemoteControlCommand.ACTION_CYCLE_PLAY_MODE)
            is WearPlaybackAction.SeekTo -> RemoteControlCommand(RemoteControlCommand.ACTION_SEEK_TO, longArg = action.positionMs)
            is WearPlaybackAction.SeekBy -> {
                val targetPos = (_uiState.value.remotePlayback.positionMs + action.deltaMs).coerceAtLeast(0L)
                RemoteControlCommand(RemoteControlCommand.ACTION_SEEK_TO, longArg = targetPos)
            }
            else -> return
        }
        // A progress gesture describes the sampled track, not whichever
        // phone/track happens to be current when a queued handshake completes.
        val expectedSeek = _uiState.value.takeIf { command.action == RemoteControlCommand.ACTION_SEEK_TO }
        scope.launch {
            val transport = resolveTransport() ?: return@launch
            if (expectedSeek != null) {
                val current = _uiState.value
                val expectedTrack = expectedSeek.remotePlayback.currentTrack ?: return@launch
                val currentTrack = current.remotePlayback.currentTrack ?: return@launch
                val matchingTrack = if (expectedTrack.mediaId.isNotBlank())
                    expectedTrack.mediaId == currentTrack.mediaId
                else expectedTrack.title == currentTrack.title && expectedTrack.artist == currentTrack.artist
                if (!matchingTrack || current.target != PlaybackTarget.Phone ||
                    current.remoteVolumeEpoch != expectedSeek.remoteVolumeEpoch ||
                    !current.samePeer(expectedSeek)) return@launch
            }
            val peer = _uiState.value
            transport.sendCommand(command).onSuccess { remote ->
                _uiState.update { if (it.sameConnection(peer)) it.withRemotePlayback(remote, SystemClock.elapsedRealtime()) else it }
            }
        }
    }

    fun setRemoteVolume(percent: Int) {
        val request = PendingWearVolume(volumeSequence.incrementAndGet(), percent.coerceIn(0, 100))
        _uiState.update { state ->
            if (!state.isConnected || state.target != PlaybackTarget.Phone ||
                state.remotePlayback.volumePercent == request.percent) state
            else state.copy(
                pendingRemoteVolume = request,
                remotePlayback = state.remotePlayback.copy(volumePercent = request.percent),
            )
        }
        if (_uiState.value.pendingRemoteVolume == request) volumeRequests.trySend(Unit)
    }

    fun pullFromPhone() {
        scope.launch {
            _uiState.update { it.copy(isSyncing = true, transferProgress = null, statusMessage = null) }
            val transport = resolveTransport()
            if (transport == null) {
                _uiState.update { it.copy(isSyncing = false, statusMessage = "请先连接手机") }
                return@launch
            }
            val strategy = _uiState.value.syncStrategy
            transport.pullSyncBundle(strategy).fold(
                onSuccess = { bundle ->
                    try {
                        applySyncBundleLocally(bundle)
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        _uiState.update { it.copy(isSyncing = false, statusMessage = "同步写入失败，请检查存储空间后重试") }
                        return@launch
                    }
                    val listCount = bundle.userLists.size + 2
                    _uiState.update {
                        it.copy(
                            isSyncing = false,
                            statusMessage = "已同步 $listCount 个歌单 · 手机试听列表 ${bundle.defaultList.size} 首 · ${bundle.customScripts.size} 个音源",
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isSyncing = false, statusMessage = err.message?.take(64) ?: "同步失败")
                    }
                },
            )
        }
    }

    fun pushToPhone() {
        scope.launch {
            _uiState.update { it.copy(isSyncing = true, statusMessage = null) }
            val transport = resolveTransport()
            if (transport == null) {
                _uiState.update { it.copy(isSyncing = false, statusMessage = "请先连接手机") }
                return@launch
            }
            val bundle = buildLocalSyncBundle(_uiState.value.syncStrategy)
            transport.pushSyncBundle(bundle).fold(
                onSuccess = { ok ->
                    _uiState.update {
                        it.copy(
                            isSyncing = false,
                            statusMessage = if (ok) "已推送至手机" else "手机端拒绝写入",
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isSyncing = false, statusMessage = err.message?.take(64) ?: "推送失败")
                    }
                },
            )
        }
    }

    /**
     * When connected to the phone, allows resolving online `musicUrl` through the phone's
     * user-imported custom JS source without loading QuickJS on the watch.
     */
    suspend fun tryProxyResolveUrl(song: MusicInfo, quality: Quality, exactQuality: Boolean = false): ProxyUrlResponse? {
        if (!_uiState.value.isConnected) return null
        val canonical = song.canonicalizeSodaAlias()
        if (isSodaSource(canonical.source) && !canonical.hasUsableSodaIdentity()) return null
        val transport = resolveTransport() ?: return null
        // Older phones ignore the provenance fields and would send a QS ID to
        // SD. Never forward a provenance-bound track without explicit support.
        if (canonical.sodaSyncOrigin().isNotEmpty()) {
            val ping = transport.ping().getOrNull() ?: return null
            if (!ping.ok || !ping.sodaAliasRouting) return null
        }
        return transport.requestProxyUrl(ProxyUrlRequest(canonical, quality, exactQuality)).getOrNull()
    }

    fun fetchPhoneOfflineCatalog() {
        scope.launch {
            _uiState.update { it.copy(isLoadingOfflineCatalog = true) }
            val transport = resolveTransport()
            if (transport == null) {
                _uiState.update { it.copy(isLoadingOfflineCatalog = false, phoneOfflineCatalog = emptyList()) }
                return@launch
            }
            transport.fetchOfflineCatalog().fold(
                onSuccess = { catalog ->
                    _uiState.update {
                        it.copy(isLoadingOfflineCatalog = false, phoneOfflineCatalog = catalog.items)
                    }
                },
                onFailure = {
                    _uiState.update { it.copy(isLoadingOfflineCatalog = false) }
                },
            )
        }
    }

    fun pullOfflineTrack(desc: OfflineTrackDescriptor) {
        scope.launch {
            _uiState.update { it.copy(isSyncing = true, transferProgress = 0.05f, statusMessage = desc.title) }
            val transport = resolveTransport()
            if (transport == null) {
                _uiState.update { it.copy(isSyncing = false, transferProgress = null, statusMessage = "未连接手机") }
                return@launch
            }
            runCatching {
                val directory = File(WearFileRepository(context).ensureAppSubdir("Music"), "Downloads")
                transport.fetchOfflineAudioChunks(desc, directory) { progress ->
                    _uiState.update { it.copy(transferProgress = progress) }
                }.getOrThrow()
            }.fold(
                onSuccess = {
                    downloadController.refreshDownloadedFiles()
                    _uiState.update {
                        it.copy(isSyncing = false, transferProgress = null, statusMessage = "已接收 ${desc.title}")
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isSyncing = false,
                            transferProgress = null,
                            statusMessage = err.message?.take(64) ?: "传输失败",
                        )
                    }
                },
            )
        }
    }

    fun startRemotePolling() {
        if (remotePollJob?.isActive == true) return
        remotePollJob = scope.launch {
            while (isActive && _uiState.value.target == PlaybackTarget.Phone) {
                refreshRemoteStateNow()
                delay(REMOTE_POLL_MS)
            }
        }
    }

    fun stopRemotePolling() {
        remotePollJob?.cancel()
        remotePollJob = null
    }

    private suspend fun refreshRemoteStateNow() {
        val transport = resolveTransport() ?: return
        val peer = _uiState.value
        transport.fetchRemoteState().onSuccess { remote ->
            _uiState.update { if (it.sameConnection(peer)) it.withRemotePlayback(remote, SystemClock.elapsedRealtime()) else it }
        }.onFailure {
            Log.d(TAG, "Remote state poll failed: ${it.javaClass.simpleName}")
            _uiState.update { state ->
                if (state.sameConnection(peer)) {
                    state.disconnected().copy(statusMessage = "手机连接已中断")
                } else state
            }
        }
    }

    private suspend fun resolveTransport(verify: Boolean = false): WearPeerTransport? = handshake.withLock {
        val peer = _uiState.value
        if (!verify && peer.isConnected) return@withLock peer.lanClient()
        val result = verifyWearPeer(peer.lanClient())
        val verified = result.getOrNull()
        _uiState.update { state ->
            when {
                !state.samePeer(peer) -> state
                verified == null -> state.disconnected().copy(
                    statusMessage = result.exceptionOrNull()?.message?.take(64) ?: "连接失败",
                )
                else -> {
                    val name = verified.ping.deviceName.ifBlank { "Phone" }
                    val newConnection = verify || state.connectedDeviceName != name
                    state.copy(
                        connectedDeviceName = name,
                        statusMessage = if (verify) "已连接 $name" else state.statusMessage,
                        remoteVolumeEpoch = state.remoteVolumeEpoch + if (newConnection) 1 else 0,
                        pendingRemoteVolume = if (newConnection) null else state.pendingRemoteVolume,
                    )
                }
            }
        }
        verified?.transport?.takeIf { _uiState.value.samePeer(peer) }
    }

    private fun buildLocalSyncBundle(strategy: SyncMergeStrategy): SyncBundlePayload {
        val userLists = songListManager.lists.value.map {
            SyncPlaylistMeta(it.id, it.name, it.source, it.sourceListId)
        }
        val userSongs = userLists.associate { it.id to songListManager.getSongs(it.id) }
        val scripts = userApiManager.apiList.value.mapNotNull { info ->
            val raw = scriptsPrefs.getString(info.id, null)?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            UserApiSyncScript(info, raw)
        }
        return SyncBundlePayload(
            strategy = strategy,
            defaultList = songListManager.getSongs(ListIds.DEFAULT),
            loveList = songListManager.getSongs(ListIds.LOVE),
            userLists = userLists,
            userListSongs = userSongs,
            customScripts = scripts,
            generatedAtMs = System.currentTimeMillis(),
        )
    }

    private fun applySyncBundleLocally(bundle: SyncBundlePayload) {
        fun applySongs(id: String, incoming: List<MusicInfo>) {
            val local = songListManager.getSongs(id)
            val ordered = songsInPhoneOrder(incoming, local, bundle.strategy)
            if (local != ordered) {
                songListManager.setSongs(id, ordered)
                check(songListManager.getSongs(id).map { it.id } == ordered.map { it.id })
            }
        }
        applySongs(ListIds.DEFAULT, bundle.defaultList)
        applySongs(ListIds.LOVE, bundle.loveList)
        bundle.userLists.forEach { meta ->
            if (meta.id.isBlank() || meta.id == ListIds.DEFAULT || meta.id == ListIds.LOVE) return@forEach
            val songs = bundle.userListSongs[meta.id].orEmpty()
            val exists = songListManager.lists.value.any { it.id == meta.id }
            if (!exists) {
                songListManager.importList(meta.id, meta.name, emptyList())
            }
            applySongs(meta.id, songs)
        }
        bundle.customScripts.forEach { script ->
            if (userApiManager.apiList.value.none { it.id == script.info.id }) {
                userApiManager.importApi(script.scriptContent, script.info)
            }
        }
    }

    companion object {
        private const val TAG = "WearSync"
        private const val PREFS_NAME = "wear_companion_sync_prefs"
        private const val KEY_TARGET = "playback_target"
        private const val KEY_RETIRED_CHANNEL = "preferred_channel"
        private const val KEY_STRATEGY = "sync_strategy"
        private const val KEY_LAN_HOST = "lan_host"
        private const val KEY_LAN_PORT = "lan_port"
        private const val KEY_PAIR_CODE = "pairing_code"
    }
}
