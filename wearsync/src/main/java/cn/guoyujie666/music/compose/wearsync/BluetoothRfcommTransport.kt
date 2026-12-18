package cn.guoyujie666.music.compose.wearsync

import java.io.File
import java.util.UUID

/**
 * Reserved extension slot for future direct Bluetooth SPP/RFCOMM sync without Wi-Fi or GMS.
 * Implements [WearPeerTransport] so higher layers remain transport-agnostic.
 */
class BluetoothRfcommTransport : WearPeerTransport {
    override val kind: WearTransportKind = WearTransportKind.BluetoothRfcomm

    override suspend fun isAvailable(): Boolean = false

    override suspend fun ping(): Result<PingResponse> = unsupported()
    override suspend fun fetchRemoteState(): Result<RemotePlaybackState> = unsupported()
    override suspend fun sendCommand(command: RemoteControlCommand): Result<RemotePlaybackState> = unsupported()
    override suspend fun pullSyncBundle(strategy: SyncMergeStrategy): Result<SyncBundlePayload> = unsupported()
    override suspend fun pushSyncBundle(bundle: SyncBundlePayload): Result<Boolean> = unsupported()
    override suspend fun requestProxyUrl(request: ProxyUrlRequest): Result<ProxyUrlResponse> = unsupported()
    override suspend fun fetchOfflineCatalog(): Result<OfflineCatalogResponse> = unsupported()
    override suspend fun fetchOfflineAudioChunks(
        track: OfflineTrackDescriptor,
        directory: File,
        onProgress: (Float) -> Unit,
    ): Result<File> = unsupported()

    private fun <T> unsupported(): Result<T> =
        Result.failure(UnsupportedOperationException("Bluetooth RFCOMM transport not enabled yet"))

    companion object {
        val SERVICE_UUID: UUID = UUID.fromString("8d9f2a10-4b7c-4f2d-9c5e-1a2b3c4d5e6f")
    }
}
