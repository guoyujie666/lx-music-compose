package cn.guoyujie666.music.compose.wearsync

import android.content.Context
import androidx.annotation.RequiresApi
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.tasks.Task
import com.google.android.gms.wearable.MessageClient
import com.google.android.gms.wearable.Wearable
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Standard GMS Wear Data Layer transport (`MessageClient` / `NodeClient`).
 * Safely checks GMS availability at runtime so non-GMS / China-ROM watches and phones
 * gracefully report [isAvailable] = false and fall back to [LanSyncClient] without crashing.
 */
class WearDataLayerTransport(
    private val context: Context,
) : WearPeerTransport {

    override val kind: WearTransportKind = WearTransportKind.DataLayer

    private fun isGmsPlayServicesAvailable(): Boolean = runCatching {
        GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context) == ConnectionResult.SUCCESS
    }.getOrDefault(false)

    private fun findConnectedNodeId(): String? {
        if (!isGmsPlayServicesAvailable()) return null
        return runCatching {
            val nodes = awaitTask(Wearable.getNodeClient(context).connectedNodes, 2_000L)
            nodes?.firstOrNull { it.isNearby }?.id ?: nodes?.firstOrNull()?.id
        }.getOrNull()
    }

    override suspend fun isAvailable(): Boolean = withContext(Dispatchers.IO) {
        findConnectedNodeId() != null
    }

    override suspend fun ping(): Result<PingResponse> =
        sendRequest(PATH_PING, "") { WearSyncCodec.decode(it) }

    override suspend fun fetchRemoteState(): Result<RemotePlaybackState> =
        sendRequest(PATH_STATE, "") { WearSyncCodec.decode(it) }

    override suspend fun sendCommand(command: RemoteControlCommand): Result<RemotePlaybackState> =
        sendRequest(PATH_COMMAND, WearSyncCodec.encode(command)) { WearSyncCodec.decode(it) }

    override suspend fun pullSyncBundle(strategy: SyncMergeStrategy): Result<SyncBundlePayload> =
        sendRequest(PATH_PULL_SYNC, strategy.name) { WearSyncCodec.decode(it) }

    override suspend fun pushSyncBundle(bundle: SyncBundlePayload): Result<Boolean> =
        sendRequest(PATH_PUSH_SYNC, WearSyncCodec.encode(bundle)) { it == "ok" }

    override suspend fun requestProxyUrl(request: ProxyUrlRequest): Result<ProxyUrlResponse> =
        sendRequest(PATH_PROXY_URL, WearSyncCodec.encode(request)) { WearSyncCodec.decode(it) }

    override suspend fun fetchOfflineCatalog(): Result<OfflineCatalogResponse> =
        sendRequest(PATH_OFFLINE_LIST, "") { WearSyncCodec.decode(it) }

    @RequiresApi(26)
    override suspend fun fetchOfflineAudioChunks(
        track: OfflineTrackDescriptor,
        directory: File,
        onProgress: (Float) -> Unit,
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val nodeId = findConnectedNodeId() ?: error("未连接手表数据通道")
            receiveAudio(track, directory, onProgress) { index ->
                if (track.sizeBytes <= WearSyncCodec.DEFAULT_CHUNK_BYTES) {
                    val raw = requestFrom(nodeId, PATH_OFFLINE_CHUNKS, track.id)
                    WearSyncCodec.decode<List<AudioChunkPayload>>(raw).single()
                } else {
                    val request = WearSyncCodec.encode(AudioChunkRequest(track.id, index))
                    val raw = requestFrom(nodeId, PATH_OFFLINE_CHUNK, request)
                    check(raw != """{"error":"unknown_path"}""") { "请更新手机端或改用局域网传输" }
                    WearSyncCodec.decode<AudioChunkPayload>(raw)
                }
            }
        }
    }

    private fun requestFrom(nodeId: String, path: String, payload: String): String {
        val response = awaitTask(
            Wearable.getMessageClient(context).sendRequest(nodeId, path, payload.toByteArray(Charsets.UTF_8)),
            8_000L,
        ) ?: error("Wear Data Layer request timed out")
        return response.toString(Charsets.UTF_8)
    }
    private suspend fun <T> sendRequest(
        path: String,
        payload: String,
        parse: (String) -> T,
    ): Result<T> = withContext(Dispatchers.IO) {
        runCatching {
            val nodeId = findConnectedNodeId()
                ?: throw IllegalStateException("No Wear Data Layer node connected")
            parse(requestFrom(nodeId, path, payload))
        }
    }

    companion object {
        const val PATH_PING = "/lxmusic/ping"
        const val PATH_STATE = "/lxmusic/state"
        const val PATH_COMMAND = "/lxmusic/command"
        const val PATH_PULL_SYNC = "/lxmusic/sync/pull"
        const val PATH_PUSH_SYNC = "/lxmusic/sync/push"
        const val PATH_PROXY_URL = "/lxmusic/proxy-url"
        const val PATH_OFFLINE_LIST = "/lxmusic/offline/list"
        const val PATH_OFFLINE_CHUNKS = "/lxmusic/offline/chunks"
        const val PATH_OFFLINE_CHUNK = "/lxmusic/offline/chunk"

        internal fun <T> awaitTask(task: Task<T>, timeoutMs: Long): T? {
            val latch = CountDownLatch(1)
            task.addOnCompleteListener { latch.countDown() }
            if (!latch.await(timeoutMs, TimeUnit.MILLISECONDS)) return null
            if (!task.isSuccessful) throw task.exception ?: IllegalStateException("GMS Task failed")
            return task.result
        }
    }
}

/**
 * Phone-side Wear Data Layer listener bridge that delegates incoming RPC requests to [WearSyncServerHandler].
 * No-ops gracefully when GMS Wearable is unavailable on the device.
 */
class WearDataLayerServerBridge(
    private val context: Context,
    private val scope: CoroutineScope,
    private val handler: WearSyncServerHandler,
) {
    @Volatile private var listener: MessageClient.RpcService? = null
    private val audio = AudioChunkProvider(handler::findOfflineTrack)

    fun start(onReady: (Boolean) -> Unit) {
        stop()
        val gmsAvailable = runCatching {
            GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context) == ConnectionResult.SUCCESS
        }.getOrDefault(false)
        if (!gmsAvailable) return onReady(false)

        val rpc = MessageClient.RpcService { _, path, data ->
            val taskSource = com.google.android.gms.tasks.TaskCompletionSource<ByteArray>()
            scope.launch(Dispatchers.IO) {
                try {
                    val body = data.toString(Charsets.UTF_8)
                    val responseText = when (path) {
                        WearDataLayerTransport.PATH_PING ->
                            WearSyncCodec.encode(PingResponse(ok = true, deviceName = handler.deviceName(), sodaAliasRouting = true))
                        WearDataLayerTransport.PATH_STATE ->
                            WearSyncCodec.encode(handler.currentPlaybackState())
                        WearDataLayerTransport.PATH_COMMAND -> {
                            val cmd = WearSyncCodec.decode<RemoteControlCommand>(body)
                            WearSyncCodec.encode(handler.handleCommand(cmd))
                        }
                        WearDataLayerTransport.PATH_PULL_SYNC -> {
                            val strategy = runCatching { SyncMergeStrategy.valueOf(body) }
                                .getOrDefault(SyncMergeStrategy.Merge)
                            WearSyncCodec.encode(handler.buildSyncBundle(strategy))
                        }
                        WearDataLayerTransport.PATH_PUSH_SYNC -> {
                            val bundle = WearSyncCodec.decode<SyncBundlePayload>(body)
                            if (handler.applyIncomingSyncBundle(bundle)) "ok" else "fail"
                        }
                        WearDataLayerTransport.PATH_PROXY_URL -> {
                            val req = WearSyncCodec.decode<ProxyUrlRequest>(body)
                            WearSyncCodec.encode(handler.resolveProxyUrl(req))
                        }
                        WearDataLayerTransport.PATH_OFFLINE_LIST ->
                            WearSyncCodec.encode(handler.listOfflineTracks())
                        WearDataLayerTransport.PATH_OFFLINE_CHUNK -> {
                            val request = WearSyncCodec.decode<AudioChunkRequest>(body)
                            WearSyncCodec.encode(audio.chunk(request))
                        }
                        WearDataLayerTransport.PATH_OFFLINE_CHUNKS -> {
                            // Older watches only understand a single RPC containing the full array.
                            val file = handler.findOfflineTrack(body)
                            if (file == null || file.length() > WearSyncCodec.DEFAULT_CHUNK_BYTES) "[]"
                            else WearSyncCodec.encode(listOf(OfflineAudioSource(body, file).chunk(0)))
                        }
                        else -> """{"error":"unknown_path"}"""
                    }
                    taskSource.setResult(responseText.toByteArray(Charsets.UTF_8))
                } catch (e: Exception) {
                    taskSource.setException(e)
                }
            }
            taskSource.task
        }
        listener = rpc
        runCatching {
            Wearable.getMessageClient(context).addRpcService(rpc, "/lxmusic")
                .addOnCompleteListener { task ->
                    if (listener === rpc) onReady(task.isSuccessful)
                }
        }.onFailure {
            listener = null
            onReady(false)
        }
    }

    fun stop() {
        val rpc = listener ?: return
        listener = null
        runCatching { Wearable.getMessageClient(context).removeRpcService(rpc) }
    }
}
