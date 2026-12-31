package cn.guoyujie666.music.compose.wearsync

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import androidx.annotation.RequiresApi
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.net.URLEncoder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.DecodeSequenceMode
import kotlinx.serialization.json.decodeToSequence

/**
 * Lightweight zero-GMS LAN HTTP/JSON server hosted on the phone companion app.
 * Authenticates each request with the current 6-digit pairing code (`X-LX-Pair-Code`).
 */
class LanCompanionServer(
    private val handler: WearSyncServerHandler,
    initialPairingCode: String = WearSyncCodec.generatePairingCode(),
    private val pairingHost: LanPairingHost? = null,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var serverSocket: ServerSocket? = null
    @Volatile private var acceptJob: Job? = null
    @Volatile var pairingCode: String = initialPairingCode
        private set

    val isRunning: Boolean
        get() = serverSocket?.isClosed == false

    val boundPort: Int
        get() = serverSocket?.localPort ?: 0

    private val presence = LanPeerPresence()

    fun isPeerConnected(): Boolean = isRunning && presence.isConnected()

    @Synchronized
    fun installCredential(credential: String) {
        pairingCode = credential
        presence.clear()
    }

    @Synchronized
    private fun authenticatedActivity(code: String, disconnect: Boolean, peerName: String?) {
        if (pairingCode.isNotEmpty() && java.security.MessageDigest.isEqual(code.toByteArray(), pairingCode.toByteArray())) {
            if (disconnect) presence.clear() else {
                presence.record()
                cleanLanDeviceName(peerName)?.let(handler::onPeerDeviceName)
            }
        }
    }

    fun regeneratePairingCode(): String {
        var next = WearSyncCodec.generatePairingCode()
        while (next == pairingCode) next = WearSyncCodec.generatePairingCode()
        installCredential(next)
        return next
    }

    fun start(port: Int = WearSyncCodec.DEFAULT_LAN_PORT): Result<Int> = runCatching {
        stop()
        val socket = ServerSocket(port)
        serverSocket = socket
        acceptJob = scope.launch {
            while (isActive && !socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                launch {
                    try {
                        handleClient(client)
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // A disconnected client must not cancel the accept loop.
                    }
                }
            }
        }
        socket.localPort
    }

    fun stop() {
        acceptJob?.cancel()
        acceptJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        presence.clear()
    }

    private suspend fun handleClient(socket: Socket) {
        socket.use { client ->
            client.soTimeout = 15_000
            val input = BufferedInputStream(client.getInputStream())
            val output = client.getOutputStream()

            val requestLine = readLineAscii(input) ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) {
                writeResponse(output, 400, """{"error":"bad_request"}""")
                return
            }
            val method = parts[0].uppercase()
            val fullTarget = parts[1]
            val path = fullTarget.substringBefore('?')
            val queryParams = parseQueryParams(fullTarget.substringAfter('?', ""))

            val headers = mutableMapOf<String, String>()
            while (true) {
                val line = readLineAscii(input) ?: break
                if (line.isEmpty()) break
                val idx = line.indexOf(':')
                if (idx > 0) {
                    headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
                }
            }

            val providedCode = headers[HEADER_PAIR_CODE.lowercase()].orEmpty()
            val hostPairing = pairingHost
            if (hostPairing != null && method == "POST" && path in setOf(PATH_PAIR_START, PATH_PAIR_STATUS)) {
                val size = headers["content-length"]?.toIntOrNull()
                if (size == null || size !in 0..4096 || !client.inetAddress.isLanAddress()) {
                    writeResponse(output, 400, """{"error":"bad_request"}""")
                    return
                }
                val raw = readExactBytes(input, size).toString(Charsets.UTF_8)
                val result = runCatching {
                    if (path == PATH_PAIR_START) WearSyncCodec.encode(hostPairing.begin(WearSyncCodec.decode(raw)))
                    else WearSyncCodec.encode(hostPairing.status(queryParams["id"].orEmpty(), providedCode,
                        queryParams["decision"].orEmpty()))
                }
                if (result.isSuccess) writeResponse(output, 200, result.getOrThrow())
                else writeResponse(output, 400, """{"error":"pairing_unavailable"}""")
                return
            }
            if (pairingCode.isEmpty() || !java.security.MessageDigest.isEqual(providedCode.toByteArray(), pairingCode.toByteArray())) {
                writeResponse(output, 401, """{"error":"invalid_pairing_code"}""")
                return
            }

            val peerName = if (method == "GET" && path == PATH_PING) {
                headers[HEADER_DEVICE_NAME.lowercase()]?.takeIf { it.length <= 2048 }
                    ?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrNull() }
            } else null
            authenticatedActivity(providedCode, method == "POST" && path == PATH_DISCONNECT, peerName)
            val contentLength = headers["content-length"]?.toIntOrNull()?.coerceIn(0, MAX_BODY_BYTES) ?: 0
            val bodyBytes = if (contentLength > 0) readExactBytes(input, contentLength) else ByteArray(0)
            val bodyText = bodyBytes.toString(Charsets.UTF_8)

            var streaming = false
            try {
                when {
                    method == "POST" && path == PATH_DISCONNECT -> {
                        writeResponse(output, 200, """{"ok":true}""")
                    }
                    method == "GET" && path == PATH_PING -> {
                        val ping = PingResponse(ok = true, deviceName = handler.deviceName(), sodaAliasRouting = true)
                        writeResponse(output, 200, WearSyncCodec.encode(ping))
                    }
                    method == "GET" && path == PATH_STATE -> {
                        writeResponse(output, 200, WearSyncCodec.encode(handler.currentPlaybackState()))
                    }
                    method == "POST" && path == PATH_COMMAND -> {
                        val cmd = WearSyncCodec.decode<RemoteControlCommand>(bodyText)
                        val state = handler.handleCommand(cmd)
                        writeResponse(output, 200, WearSyncCodec.encode(state))
                    }
                    method == "GET" && path == PATH_SYNC -> {
                        val strategy = runCatching {
                            SyncMergeStrategy.valueOf(queryParams["strategy"] ?: SyncMergeStrategy.Merge.name)
                        }.getOrDefault(SyncMergeStrategy.Merge)
                        val bundle = handler.buildSyncBundle(strategy)
                        writeResponse(output, 200, WearSyncCodec.encode(bundle))
                    }
                    method == "POST" && path == PATH_SYNC -> {
                        val bundle = WearSyncCodec.decode<SyncBundlePayload>(bodyText)
                        val applied = handler.applyIncomingSyncBundle(bundle)
                        writeResponse(output, 200, """{"ok":$applied}""")
                    }
                    method == "POST" && path == PATH_PROXY_URL -> {
                        val req = WearSyncCodec.decode<ProxyUrlRequest>(bodyText)
                        val resp = handler.resolveProxyUrl(req)
                        writeResponse(output, 200, WearSyncCodec.encode(resp))
                    }
                    method == "GET" && path == PATH_OFFLINE_LIST -> {
                        writeResponse(output, 200, WearSyncCodec.encode(handler.listOfflineTracks()))
                    }
                    method == "GET" && path == PATH_OFFLINE_CHUNKS -> {
                        val id = queryParams["id"].orEmpty()
                        val file = handler.findOfflineTrack(id)
                        if (file == null) {
                            writeResponse(output, 404, """{"error":"track_not_found"}""")
                        } else {
                            val audio = OfflineAudioSource(id, file)
                            val length = audio.jsonLength()
                            streaming = true
                            writeHeaders(output, 200, length)
                            audio.writeJson(output)
                            output.flush()
                        }
                    }
                    else -> writeResponse(output, 404, """{"error":"not_found"}""")
                }
            } catch (e: Exception) {
                // After headers, close the connection instead of appending a second response.
                if (streaming) throw e
                val safeMsg = (e.message ?: "internal_error").replace("\"", "'").take(120)
                writeResponse(output, 500, """{"error":"$safeMsg"}""")
            }
        }
    }

    private fun writeResponse(output: OutputStream, status: Int, jsonBody: String) {
        val bytes = jsonBody.toByteArray(Charsets.UTF_8)
        writeHeaders(output, status, bytes.size.toLong())
        output.write(bytes)
        output.flush()
    }

    private fun writeHeaders(output: OutputStream, status: Int, length: Long) {
        val reason = when (status) {
            200 -> "OK"
            400 -> "Bad Request"
            401 -> "Unauthorized"
            404 -> "Not Found"
            else -> "Internal Server Error"
        }
        val header = buildString {
            append("HTTP/1.1 ").append(status).append(' ').append(reason).append("\r\n")
            append("Content-Type: application/json; charset=utf-8\r\n")
            append("Content-Length: ").append(length).append("\r\n")
            append("Connection: close\r\n\r\n")
        }.toByteArray(Charsets.UTF_8)
        output.write(header)
    }

    private fun parseQueryParams(raw: String): Map<String, String> {
        if (raw.isBlank()) return emptyMap()
        return raw.split("&").mapNotNull { pair ->
            val eq = pair.indexOf('=')
            if (eq <= 0) null
            else URLDecoder.decode(pair.substring(0, eq), "UTF-8") to
                URLDecoder.decode(pair.substring(eq + 1), "UTF-8")
        }.toMap()
    }

    companion object {
        const val HEADER_PAIR_CODE = "X-LX-Pair-Code"
        const val HEADER_DEVICE_NAME = "X-LX-Device-Name"
        const val PATH_PAIR_START = "/pair/start"
        const val PATH_PAIR_STATUS = "/pair/status"
        const val PATH_PING = "/ping"
        const val PATH_DISCONNECT = "/disconnect"
        const val PATH_STATE = "/state"
        const val PATH_COMMAND = "/command"
        const val PATH_SYNC = "/sync"
        const val PATH_PROXY_URL = "/proxy-url"
        const val PATH_OFFLINE_LIST = "/offline-list"
        const val PATH_OFFLINE_CHUNKS = "/offline-chunks"
        private const val MAX_BODY_BYTES = 16 * 1024 * 1024
    }
}

private fun readLineAscii(input: BufferedInputStream): String? {
    val out = ByteArrayOutputStream(128)
    while (out.size() <= 8192) {
        when (val b = input.read()) {
            -1 -> return null
            '\n'.code -> return out.toString(Charsets.UTF_8.name())
            '\r'.code -> Unit
            else -> out.write(b)
        }
    }
    error("Invalid LAN header")
}

private fun readExactBytes(input: BufferedInputStream, length: Int): ByteArray =
    ByteArray(length).also { java.io.DataInputStream(input).readFully(it) }

internal fun InetAddress.isLanAddress(): Boolean = !isAnyLocalAddress && !isMulticastAddress &&
    (isSiteLocalAddress || isLinkLocalAddress || isLoopbackAddress ||
        (address.size == 16 && (address[0].toInt() and 0xfe) == 0xfc))

/**
 * Watch-side zero-GMS LAN HTTP client connecting to a paired phone's [LanCompanionServer].
 */
class LanSyncClient(
    private val hostProvider: () -> String,
    private val portProvider: () -> Int,
    private val pairingCodeProvider: () -> String,
    private val context: Context? = null,
    private val deviceNameProvider: (() -> String)? = null,
) : WearPeerTransport {

    override suspend fun isAvailable(): Boolean {
        val host = hostProvider().trim()
        val port = portProvider()
        val code = pairingCodeProvider().trim()
        return host.isNotEmpty() && port in 1..65535 && isLanCredential(code)
    }

    suspend fun beginPairing(request: LanPairRequest): Result<LanPairChallenge> =
        requestJson("POST", LanCompanionServer.PATH_PAIR_START, WearSyncCodec.encode(request)) { WearSyncCodec.decode(it) }

    suspend fun pairingStatus(id: String, decision: String = ""): Result<LanPairStatus> {
        require(id.length == 48 && id.all { it in '0'..'9' || it in 'a'..'f' })
        require(decision in setOf("", "accept", "reject"))
        return requestJson("POST", "${LanCompanionServer.PATH_PAIR_STATUS}?id=$id&decision=$decision") { WearSyncCodec.decode(it) }
    }

    override suspend fun ping(): Result<PingResponse> = requestJson("GET", LanCompanionServer.PATH_PING) {
        WearSyncCodec.decode(it)
    }

    suspend fun disconnect(): Result<Boolean> = requestJson("POST", LanCompanionServer.PATH_DISCONNECT) {
        WearSyncCodec.json.parseToJsonElement(it).toString().contains("\"ok\":true")
    }

    override suspend fun fetchRemoteState(): Result<RemotePlaybackState> =
        requestJson("GET", LanCompanionServer.PATH_STATE) { WearSyncCodec.decode(it) }

    override suspend fun sendCommand(command: RemoteControlCommand): Result<RemotePlaybackState> =
        requestJson("POST", LanCompanionServer.PATH_COMMAND, WearSyncCodec.encode(command)) {
            WearSyncCodec.decode(it)
        }

    override suspend fun pullSyncBundle(strategy: SyncMergeStrategy): Result<SyncBundlePayload> =
        requestJson("GET", "${LanCompanionServer.PATH_SYNC}?strategy=${strategy.name}") {
            WearSyncCodec.decode(it)
        }

    override suspend fun pushSyncBundle(bundle: SyncBundlePayload): Result<Boolean> =
        requestJson("POST", LanCompanionServer.PATH_SYNC, WearSyncCodec.encode(bundle)) { raw ->
            raw.contains("\"ok\":true")
        }

    override suspend fun requestProxyUrl(request: ProxyUrlRequest): Result<ProxyUrlResponse> =
        requestJson("POST", LanCompanionServer.PATH_PROXY_URL, WearSyncCodec.encode(request)) {
            WearSyncCodec.decode(it)
        }

    override suspend fun fetchOfflineCatalog(): Result<OfflineCatalogResponse> =
        requestJson("GET", LanCompanionServer.PATH_OFFLINE_LIST) { WearSyncCodec.decode(it) }

    @RequiresApi(26)
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    override suspend fun fetchOfflineAudioChunks(
        track: OfflineTrackDescriptor,
        directory: File,
        onProgress: (Float) -> Unit,
    ): Result<File> {
        val id = URLEncoder.encode(track.id, "UTF-8")
        return request("GET", "${LanCompanionServer.PATH_OFFLINE_CHUNKS}?id=$id", null) { input, length ->
            check(length > 0)
            val chunks = WearSyncCodec.json.decodeToSequence<AudioChunkPayload>(
                input, DecodeSequenceMode.ARRAY_WRAPPED,
            ).iterator()
            receiveAudio(track, directory, onProgress) { index ->
                val chunk = chunks.next()
                if (index == chunk.totalChunks - 1) check(!chunks.hasNext()) { "收到多余的音频分块" }
                chunk
            }
        }
    }

    private suspend fun <T> requestJson(
        method: String,
        path: String,
        body: String? = null,
        parse: (String) -> T,
    ): Result<T> = request(method, path, body) { input, length ->
        check(length in 0..64L * 1024 * 1024) { "无效或过大的手机响应" }
        parse(readExactBytes(input, length.toInt()).toString(Charsets.UTF_8))
    }

    private suspend fun <T> request(
        method: String,
        path: String,
        body: String?,
        parse: suspend (BufferedInputStream, Long) -> T,
    ): Result<T> = withContext(Dispatchers.IO) {
        runCatching {
            val host = hostProvider().trim()
            val port = portProvider()
            val code = pairingCodeProvider().trim()
            require(host.isNotEmpty() && port in 1..65535) { "LAN peer not configured" }
            require(path == LanCompanionServer.PATH_PAIR_START || isLanCredential(code)) { "Invalid pairing credential" }

            // Wear's default network can be a Bluetooth proxy. Keep the phone's HTTP/1.1
            // protocol on a local socket, without enabling app-wide cleartext traffic.
            val manager = context?.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            @Suppress("DEPRECATION")
            val wifi = manager?.let { connectivity ->
                connectivity.allNetworks.firstOrNull { network ->
                    connectivity.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
                }
            }
            val addresses = wifi?.getAllByName(host) ?: InetAddress.getAllByName(host)
            val address = addresses.filter { it.isLanAddress() }.minByOrNull { if (it is Inet4Address) 0 else 1 }
                ?: error("请输入手机的局域网地址")
            val literal = if (address is Inet4Address) address.hostAddress else "[${address.hostAddress}]"
            val bytes = body?.toByteArray(Charsets.UTF_8) ?: ByteArray(0)
            val header = buildString {
                append("$method $path HTTP/1.1\r\nHost: $literal:$port\r\n")
                append("${LanCompanionServer.HEADER_PAIR_CODE}: $code\r\n")
                if (method == "GET" && path == LanCompanionServer.PATH_PING) {
                    cleanLanDeviceName(deviceNameProvider?.invoke())?.let {
                        append("${LanCompanionServer.HEADER_DEVICE_NAME}: ${URLEncoder.encode(it, "UTF-8")}\r\n")
                    }
                }
                append("Content-Type: application/json; charset=utf-8\r\n")
                append("Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n")
            }
            (wifi?.socketFactory?.createSocket() ?: Socket()).use { socket ->
                val shortRequest = path == LanCompanionServer.PATH_PING || path == LanCompanionServer.PATH_DISCONNECT
                socket.connect(InetSocketAddress(address, port), if (shortRequest) 1500 else 5_000)
                socket.soTimeout = if (shortRequest) 2000 else 15_000
                val output = socket.getOutputStream()
                output.write(header.toByteArray(Charsets.US_ASCII))
                output.write(bytes)
                output.flush()
                val input = BufferedInputStream(socket.getInputStream())
                val status = readLineAscii(input)?.split(' ')?.getOrNull(1)?.toIntOrNull()
                    ?: error("手机未返回有效响应")
                if (status == 401) error("配对码或凭据已失效，请重新选择设备")
                check(status == 200) { "HTTP $status" }
                var length = -1L
                while (true) {
                    val line = readLineAscii(input) ?: error("Incomplete LAN response")
                    if (line.isEmpty()) break
                    if (line.startsWith("Content-Length:", ignoreCase = true)) {
                        length = line.substringAfter(':').trim().toLong()
                    }
                }
                parse(input, length)
            }
        }
    }
}

/**
 * Android NSD (mDNS) advertiser & discoverer for zero-GMS LAN companion discovery.
 */
class LanNsdDiscovery(context: Context) {
    private val nsdManager = context.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null

    private val _peers = MutableStateFlow<List<DiscoveredLanPeer>>(emptyList())
    val peers: StateFlow<List<DiscoveredLanPeer>> = _peers.asStateFlow()

    fun registerService(deviceName: String, port: Int) {
        val manager = nsdManager ?: return
        unregisterService()
        val info = NsdServiceInfo().apply {
            // DNS-SD instance labels are limited to 63 UTF-8 bytes. The TXT
            // record carries the human-readable name separately.
            this.serviceName = "LX-Music-" + limitNameUtf8(deviceName, 54)
            setAttribute("deviceName", limitNameUtf8(deviceName, 240))
            this.serviceType = WearSyncCodec.NSD_SERVICE_TYPE
            this.port = port
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) = Unit
            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit
            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) = Unit
            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit
        }
        registrationListener = listener
        runCatching { manager.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener) }
    }

    fun unregisterService() {
        val manager = nsdManager ?: return
        val listener = registrationListener ?: return
        registrationListener = null
        runCatching { manager.unregisterService(listener) }
    }

    @Suppress("DEPRECATION")
    fun startDiscovery() {
        val manager = nsdManager ?: return
        stopDiscovery()
        _peers.value = emptyList()
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) = Unit
            override fun onDiscoveryStopped(serviceType: String) = Unit
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) = stopDiscovery()
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                if (!serviceInfo.serviceType.contains("lxmusicwear")) return
                runCatching {
                    manager.resolveService(
                        serviceInfo,
                        object : NsdManager.ResolveListener {
                            override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) = Unit
                            override fun onServiceResolved(info: NsdServiceInfo) {
                                val host = info.host?.hostAddress ?: return
                                val port = info.port
                                val name = cleanLanDeviceName(info.attributes["deviceName"]?.toString(Charsets.UTF_8))
                                    ?: info.serviceName.removePrefix("LX-Music-")
                                val peer = DiscoveredLanPeer(name, host, port, "nsd:${info.serviceName}")
                                _peers.update { existing ->
                                    (existing.filterNot { it.host == host && it.port == port } + peer)
                                }
                            }
                        },
                    )
                }
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                _peers.update { existing -> existing.filterNot { it.discoveryId == "nsd:${serviceInfo.serviceName}" } }
            }
        }
        discoveryListener = listener
        runCatching { manager.discoverServices(WearSyncCodec.NSD_SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener) }
    }

    fun stopDiscovery() {
        val manager = nsdManager ?: return
        val listener = discoveryListener ?: return
        discoveryListener = null
        runCatching { manager.stopServiceDiscovery(listener) }
    }
}

fun findLocalIpv4Address(): String {
    return runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .asSequence()
            .filter { it.isUp && !it.isLoopback && !it.isPointToPoint }
            .sortedBy { if (it.name.startsWith("wlan") || it.name.startsWith("wifi")) 0 else 1 }
            .flatMap { it.inetAddresses.toList().asSequence() }
            .filterIsInstance<Inet4Address>()
            .filter { it.isSiteLocalAddress || it.isLinkLocalAddress }
            .mapNotNull { it.hostAddress }
            .firstOrNull { !it.startsWith("127.") }
            ?: "127.0.0.1"
    }.getOrDefault("127.0.0.1")
}
