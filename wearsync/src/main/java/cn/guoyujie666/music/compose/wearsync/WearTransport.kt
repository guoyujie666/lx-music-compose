package cn.guoyujie666.music.compose.wearsync

import androidx.annotation.RequiresApi
import java.io.File

/** Watch-to-phone LAN transport contract. */
interface WearPeerTransport {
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
 * Phone-side handler for [LanCompanionServer].
 */
interface WearSyncServerHandler {
    fun deviceName(): String
    fun onPeerDeviceName(name: String) = Unit

    suspend fun currentPlaybackState(): RemotePlaybackState

    suspend fun handleCommand(command: RemoteControlCommand): RemotePlaybackState

    suspend fun buildSyncBundle(strategy: SyncMergeStrategy): SyncBundlePayload

    suspend fun applyIncomingSyncBundle(bundle: SyncBundlePayload): Boolean

    suspend fun resolveProxyUrl(request: ProxyUrlRequest): ProxyUrlResponse

    suspend fun listOfflineTracks(): OfflineCatalogResponse

    suspend fun findOfflineTrack(trackId: String): File?

    suspend fun acceptIncomingAudioFile(fileName: String, bytes: ByteArray): Boolean = false
}

data class VerifiedWearPeer(val transport: WearPeerTransport, val ping: PingResponse)

/** Verify the paired LAN endpoint with a single idempotent ping before sending commands. */
suspend fun verifyWearPeer(lan: WearPeerTransport): Result<VerifiedWearPeer> {
    if (!lan.isAvailable()) {
        return Result.failure(IllegalStateException("请先在局域网配对页面选择手机并确认配对"))
    }
    val response = lan.ping()
    val ping = response.getOrNull()
    if (ping != null && ping.ok && ping.protocolVersion == PingResponse.PROTOCOL_VERSION) {
        return Result.success(VerifiedWearPeer(lan, ping))
    }
    val failure = response.exceptionOrNull() ?: IllegalStateException("手机拒绝连接或协议版本不匹配")
    if (failure is kotlinx.coroutines.CancellationException) throw failure
    return Result.failure(failure)
}
