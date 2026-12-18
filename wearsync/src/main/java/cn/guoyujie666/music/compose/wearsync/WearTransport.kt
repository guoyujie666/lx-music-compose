package cn.guoyujie666.music.compose.wearsync

import androidx.annotation.RequiresApi
import java.io.File

/**
 * Unified transport abstraction implemented by:
 * 1. [WearDataLayerTransport] (standard GMS watches via Wear Data Layer)
 * 2. [LanSyncClient] (GMS-free / restricted watches via LAN Wi-Fi + 6-digit pairing code)
 * 3. [BluetoothRfcommTransport] (reserved extension slot for future direct Bluetooth SPP)
 */
interface WearPeerTransport {
    val kind: WearTransportKind

    suspend fun isAvailable(): Boolean

    suspend fun ping(): Result<PingResponse>

    suspend fun fetchRemoteState(): Result<RemotePlaybackState>

    suspend fun sendCommand(command: RemoteControlCommand): Result<RemotePlaybackState>

    suspend fun pullSyncBundle(strategy: SyncMergeStrategy): Result<SyncBundlePayload>

    suspend fun pushSyncBundle(bundle: SyncBundlePayload): Result<Boolean>

    suspend fun requestProxyUrl(request: ProxyUrlRequest): Result<ProxyUrlResponse>

    suspend fun fetchOfflineCatalog(): Result<OfflineCatalogResponse>

    @RequiresApi(26)
    suspend fun fetchOfflineAudioChunks(
        track: OfflineTrackDescriptor,
        directory: File,
        onProgress: (Float) -> Unit = {},
    ): Result<File>
}

/**
 * Phone-side handler invoked identically by both [LanCompanionServer] and [WearDataLayerServerBridge].
 */
interface WearSyncServerHandler {
    fun deviceName(): String

    suspend fun currentPlaybackState(): RemotePlaybackState

    suspend fun handleCommand(command: RemoteControlCommand): RemotePlaybackState

    suspend fun buildSyncBundle(strategy: SyncMergeStrategy): SyncBundlePayload

    suspend fun applyIncomingSyncBundle(bundle: SyncBundlePayload): Boolean

    suspend fun resolveProxyUrl(request: ProxyUrlRequest): ProxyUrlResponse

    suspend fun listOfflineTracks(): OfflineCatalogResponse

    suspend fun findOfflineTrack(trackId: String): File?

    suspend fun acceptIncomingAudioFile(fileName: String, bytes: ByteArray): Boolean = false
}

/**
 * Selects the best available transport according to the user's [WearTransportKind] preference.
 */
suspend fun selectActiveTransport(
    preferred: WearTransportKind,
    dataLayer: WearPeerTransport,
    lan: WearPeerTransport,
    bluetooth: WearPeerTransport? = null,
): WearPeerTransport? = when (preferred) {
    WearTransportKind.DataLayer -> dataLayer.takeIf { it.isAvailable() }
    WearTransportKind.Lan -> lan.takeIf { it.isAvailable() }
    WearTransportKind.BluetoothRfcomm -> bluetooth?.takeIf { it.isAvailable() }
    WearTransportKind.Auto -> when {
        dataLayer.isAvailable() -> dataLayer
        lan.isAvailable() -> lan
        bluetooth?.isAvailable() == true -> bluetooth
        else -> null
    }
}

data class VerifiedWearPeer(val transport: WearPeerTransport, val ping: PingResponse)

/** Only probe with an idempotent ping. Never replay a command/write on a second transport. */
suspend fun verifyWearPeer(
    preferred: WearTransportKind,
    dataLayer: WearPeerTransport,
    lan: WearPeerTransport,
    bluetooth: WearPeerTransport? = null,
): Result<VerifiedWearPeer> {
    val candidates = when (preferred) {
        WearTransportKind.Auto -> listOfNotNull(dataLayer, lan, bluetooth)
        else -> listOfNotNull(selectActiveTransport(preferred, dataLayer, lan, bluetooth))
    }
    var failure: Throwable? = null
    for (transport in candidates) {
        if (preferred == WearTransportKind.Auto && !transport.isAvailable()) continue
        val response = transport.ping()
        val ping = response.getOrNull()
        if (ping != null && ping.ok && ping.protocolVersion == PingResponse.PROTOCOL_VERSION) {
            return Result.success(VerifiedWearPeer(transport, ping))
        }
        failure = response.exceptionOrNull() ?: IllegalStateException("手机拒绝连接或协议版本不匹配")
        if (failure is kotlinx.coroutines.CancellationException) throw failure
    }
    return Result.failure(failure ?: IllegalStateException("未找到可用通道，请检查手机互联设置和配对信息"))
}
