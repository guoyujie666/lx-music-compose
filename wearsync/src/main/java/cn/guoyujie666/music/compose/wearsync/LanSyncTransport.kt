package cn.guoyujie666.music.compose.wearsync

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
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

/**
 * Lightweight zero-GMS LAN HTTP/JSON server hosted on the phone companion app.
 * Authenticates every request with a 6-digit one-time pairing code header (`X-LX-Pair-Code`).
 */
class LanCompanionServer(
    private val handler: WearSyncServerHandler,
    initialPairingCode: String = WearSyncCodec.generatePairingCode(),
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

    fun regeneratePairingCode(): String {
        val next = WearSyncCodec.generatePairingCode()
        pairingCode = next
        return next
    }

    fun start(port: Int = WearSyncCodec.DEFAULT_LAN_PORT): Result<Int> = runCatching {
        stop()
        val socket = ServerSocket(port)
        serverSocket = socket
        acceptJob = scope.launch {
            while (isActive && !socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                launch { handleClient(client) }
            }
        }
        socket.localPort
    }

    fun stop() {
        acceptJob?.cancel()
        acceptJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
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
            if (providedCode != pairingCode) {
                writeResponse(output, 401, """{"error":"invalid_pairing_code"}""")
                return
            }

            val contentLength = headers["content-length"]?.toIntOrNull()?.coerceIn(0, MAX_BODY_BYTES) ?: 0
            val bodyBytes = if (contentLength > 0) readExactBytes(input, contentLength) else ByteArray(0)
            val bodyText = bodyBytes.toString(Charsets.UTF_8)

            try {
                when {
                    method == "GET" && path == PATH_PING -> {
                        val ping = PingResponse(ok = true, deviceName = handler.deviceName())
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
                        val loaded = handler.readOfflineTrackBytes(id)
                        if (loaded == null) {
                            writeResponse(output, 404, """{"error":"track_not_found"}""")
                        } else {
                            val (desc, bytes) = loaded
                            val chunks = WearSyncCodec.splitAudioIntoChunks(desc.id, desc.fileName, bytes)
                            writeResponse(output, 200, WearSyncCodec.encode(chunks))
                        }
                    }
                    else -> writeResponse(output, 404, """{"error":"not_found"}""")
                }
            } catch (e: Exception) {
                val safeMsg = (e.message ?: "internal_error").replace("\"", "'").take(120)
                writeResponse(output, 500, """{"error":"$safeMsg"}""")
            }
        }
    }

    private fun readLineAscii(input: BufferedInputStream): String? {
        val out = ByteArrayOutputStream(128)
        while (true) {
            val b = input.read()
            if (b == -1) return if (out.size() == 0) null else out.toString(Charsets.UTF_8.name())
            if (b == '\n'.code) break
            if (b != '\r'.code) out.write(b)
            if (out.size() > 8192) break
        }
        return out.toString(Charsets.UTF_8.name())
    }

    private fun readExactBytes(input: BufferedInputStream, length: Int): ByteArray {
        val buf = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val read = input.read(buf, offset, length - offset)
            if (read <= 0) break
            offset += read
        }
        return if (offset == length) buf else buf.copyOf(offset)
    }

    private fun writeResponse(output: OutputStream, status: Int, jsonBody: String) {
        val reason = when (status) {
            200 -> "OK"
            400 -> "Bad Request"
            401 -> "Unauthorized"
            404 -> "Not Found"
            else -> "Internal Server Error"
        }
        val bodyBytes = jsonBody.toByteArray(Charsets.UTF_8)
        val header = buildString {
            append("HTTP/1.1 ").append(status).append(' ').append(reason).append("\r\n")
            append("Content-Type: application/json; charset=utf-8\r\n")
            append("Content-Length: ").append(bodyBytes.size).append("\r\n")
            append("Connection: close\r\n\r\n")
        }.toByteArray(Charsets.UTF_8)
        output.write(header)
        output.write(bodyBytes)
        output.flush()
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
        const val PATH_PING = "/ping"
        const val PATH_STATE = "/state"
        const val PATH_COMMAND = "/command"
        const val PATH_SYNC = "/sync"
        const val PATH_PROXY_URL = "/proxy-url"
        const val PATH_OFFLINE_LIST = "/offline-list"
        const val PATH_OFFLINE_CHUNKS = "/offline-chunks"
        private const val MAX_BODY_BYTES = 16 * 1024 * 1024
    }
}

/**
 * Watch-side zero-GMS LAN HTTP client connecting to a paired phone's [LanCompanionServer].
 */
class LanSyncClient(
    private val hostProvider: () -> String,
    private val portProvider: () -> Int,
    private val pairingCodeProvider: () -> String,
) : WearPeerTransport {

    override val kind: WearTransportKind = WearTransportKind.Lan

    override suspend fun isAvailable(): Boolean {
        val host = hostProvider().trim()
        val port = portProvider()
        val code = pairingCodeProvider().trim()
        return host.isNotEmpty() && port in 1..65535 && WearSyncCodec.isValidPairingCode(code)
    }

    override suspend fun ping(): Result<PingResponse> = requestJson("GET", LanCompanionServer.PATH_PING) {
        WearSyncCodec.decode(it)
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

    override suspend fun fetchOfflineAudioChunks(
        trackId: String,
        onProgress: (Float) -> Unit,
    ): Result<ByteArray> = withContext(Dispatchers.IO) {
        val encodedId = URLEncoder.encode(trackId, "UTF-8")
        requestJson<List<AudioChunkPayload>>(
            method = "GET",
            path = "${LanCompanionServer.PATH_OFFLINE_CHUNKS}?id=$encodedId",
        ) { WearSyncCodec.decode(it) }.fold(
            onSuccess = { chunks ->
                val first = chunks.firstOrNull()
                    ?: return@withContext Result.failure(IllegalStateException("Empty chunk stream"))
                val assembler = AudioChunkAssembler(
                    transferId = first.transferId,
                    fileName = first.fileName,
                    totalChunks = first.totalChunks,
                    expectedSha256 = first.sha256Hex,
                )
                for (chunk in chunks) {
                    assembler.accept(chunk)
                    onProgress(assembler.progress)
                }
                assembler.assembleAndVerify()
            },
            onFailure = { Result.failure(it) },
        )
    }

    private suspend fun <T> requestJson(
        method: String,
        path: String,
        body: String? = null,
        parse: (String) -> T,
    ): Result<T> = withContext(Dispatchers.IO) {
        runCatching {
            val host = hostProvider().trim()
            val port = portProvider()
            val code = pairingCodeProvider().trim()
            require(host.isNotEmpty() && port in 1..65535) { "LAN peer not configured" }
            require(WearSyncCodec.isValidPairingCode(code)) { "Invalid 6-digit pairing code" }

            val url = URL("http://$host:$port$path")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 5_000
                readTimeout = 15_000
                setRequestProperty(LanCompanionServer.HEADER_PAIR_CODE, code)
                setRequestProperty("Accept", "application/json")
                if (body != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                }
            }
            try {
                if (body != null) {
                    conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                }
                val status = conn.responseCode
                val stream = if (status in 200..299) conn.inputStream else conn.errorStream
                val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                if (status !in 200..299) {
                    throw IllegalStateException("HTTP $status: $text")
                }
                parse(text)
            } finally {
                conn.disconnect()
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

    fun registerService(serviceName: String, port: Int) {
        val manager = nsdManager ?: return
        unregisterService()
        val info = NsdServiceInfo().apply {
            this.serviceName = serviceName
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
                                val peer = DiscoveredLanPeer(info.serviceName, host, port)
                                _peers.update { existing ->
                                    (existing.filterNot { it.host == host && it.port == port } + peer)
                                }
                            }
                        },
                    )
                }
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                _peers.update { existing -> existing.filterNot { it.name == serviceInfo.serviceName } }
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
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList().asSequence() }
            .filterIsInstance<Inet4Address>()
            .mapNotNull { it.hostAddress }
            .firstOrNull { !it.startsWith("127.") }
            ?: "127.0.0.1"
    }.getOrDefault("127.0.0.1")
}
