package cn.guoyujie666.music.compose.wearsync

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Network
import kotlinx.coroutines.delay
import android.net.wifi.WifiManager
import java.net.DatagramPacket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

/** LocalSend-style discovery: announce + direct reply, independent of Android NSD.
 * Only metadata is advertised; neither a PIN nor a session credential is included.
 */
@Serializable
internal data class LanAnnouncement(
    val protocol: String = "lx-discovery/1",
    val kind: String,
    val id: String,
    val role: String,
    val name: String,
    val port: Int,
    val target: String = "",
) {
    fun valid() = protocol == "lx-discovery/1" &&
        kind in setOf("hello", "reply", "invite") &&
        role in setOf("phone", "watch") && id.length in 1..64 &&
        name.length in 1..128 && port in 1..65535 && target.length <= 64

    fun peerFor(localId: String, localRole: String, source: InetAddress): DiscoveredLanPeer? {
        if (!valid() || id == localId || role == localRole || !source.isLanAddress() ||
            (target.isNotEmpty() && target != localId) ||
            (kind == "invite" && (localRole != "watch" || target != localId))) return null
        return DiscoveredLanPeer(name, source.hostAddress ?: return null, port, id)
    }
}

class LanPeerDiscovery(context: Context, private val role: String, private val name: String) {
    private val app = context.applicationContext
    private val id = UUID.randomUUID().toString()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    @Volatile private var generation = 0L
    @Volatile private var socket: MulticastSocket? = null
    @Volatile private var advertisedPort = 0
    private val _peers = MutableStateFlow<List<DiscoveredLanPeer>>(emptyList())
    val peers: StateFlow<List<DiscoveredLanPeer>> = _peers.asStateFlow()
    private val _invitation = MutableStateFlow<DiscoveredLanPeer?>(null)
    val invitation: StateFlow<DiscoveredLanPeer?> = _invitation.asStateFlow()

    @Synchronized
    fun start(port: Int) {
        advertisedPort = port
        if (job?.isActive == true) return
        _peers.value = emptyList()
        val ticket = ++generation
        val worker = scope.launch {
            val manager = app.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            // Wear can leave Wi-Fi dormant while Bluetooth is the default network.
            // Request a local Wi-Fi network only while the discovery screen is active.
            val callback = if (role == "watch" && manager != null) {
                object : ConnectivityManager.NetworkCallback() {}.let { cb ->
                    runCatching {
                        manager.requestNetwork(NetworkRequest.Builder()
                            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(), cb)
                        cb
                    }.getOrNull()
                }
            } else null
            @Suppress("DEPRECATION")
            fun currentWifi(): Network? = manager?.allNetworks?.firstOrNull {
                manager.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
            }
            try {
                while (isActive && generation == ticket) {
                    val wifi = currentWifi()
                    val iface = wifi?.let { manager?.getLinkProperties(it)?.interfaceName }
                        ?.let { runCatching { NetworkInterface.getByName(it) }.getOrNull() }
                    val interfaces = if (iface != null) listOf(iface) else runCatching {
                        NetworkInterface.getNetworkInterfaces().toList().filter {
                            it.isUp && !it.isLoopback && !it.isPointToPoint &&
                                it.interfaceAddresses.any { a -> a.address is Inet4Address && a.address.isLanAddress() }
                        }
                    }.getOrDefault(emptyList())
                    val group = InetAddress.getByName(GROUP)
                    val destinations = (interfaces.flatMap { it.interfaceAddresses.mapNotNull { a -> a.broadcast } } +
                        InetAddress.getByName("255.255.255.255") + group).distinct()
                    val lock = runCatching {
                        (app.getSystemService(Context.WIFI_SERVICE) as? WifiManager)
                            ?.createMulticastLock("lx-lan-discovery")?.apply { setReferenceCounted(false); acquire() }
                    }.getOrNull()
                    val seen = mutableMapOf<String, Pair<DiscoveredLanPeer, Long>>()
                    try {
                        MulticastSocket(null).use { s ->
                            s.reuseAddress = true
                            s.broadcast = true
                            s.timeToLive = 1
                            if (wifi != null) runCatching { wifi.bindSocket(s) }
                            s.bind(InetSocketAddress(PORT))
                            s.soTimeout = 750
                            if (iface != null) runCatching { s.networkInterface = iface }
                            interfaces.forEach { nic ->
                                runCatching { s.joinGroup(InetSocketAddress(group, PORT), nic) }
                            }
                            synchronized(this@LanPeerDiscovery) {
                                if (!isActive || generation != ticket) return@use
                                socket = s
                            }
                            var sentAt = 0L
                            val buffer = ByteArray(2048)
                            while (isActive && generation == ticket && !s.isClosed) {
                                val now = android.os.SystemClock.elapsedRealtime()
                                if (now - sentAt >= 2000 || sentAt == 0L) {
                                    if (currentWifi() != wifi) break
                                    destinations.forEach { address -> send(s, "hello", address, PORT) }
                                    sentAt = now
                                }
                                val packet = DatagramPacket(buffer, buffer.size)
                                try {
                                    s.receive(packet)
                                    val msg = runCatching {
                                        WearSyncCodec.decode<LanAnnouncement>(String(packet.data, packet.offset, packet.length, Charsets.UTF_8))
                                    }.getOrNull()
                                    val peer = msg?.peerFor(id, role, packet.address)
                                    if (msg != null && peer != null) {
                                        if (seen.size < 64 || seen.containsKey(msg.id)) seen[msg.id] = peer to android.os.SystemClock.elapsedRealtime()
                                        if (msg.kind == "hello") send(s, "reply", packet.address, packet.port, msg.id)
                                        if (generation == ticket && msg.kind == "invite" && role == "watch" && msg.role == "phone" && msg.target == id) {
                                            _invitation.value = peer
                                        }
                                    }
                                } catch (_: SocketTimeoutException) {
                                    // Regular heartbeat and peer expiry.
                                }
                                seen.entries.removeAll { android.os.SystemClock.elapsedRealtime() - it.value.second > 8000 }
                                if (generation == ticket) _peers.value = seen.values.map { it.first }.sortedBy { it.name }
                            }
                        }
                    } catch (_: java.io.IOException) {
                        // NSD is retained as a separate fallback on the watch.
                    } finally {
                        if (generation == ticket) socket = null
                        runCatching { if (lock?.isHeld == true) lock.release() }
                        if (generation == ticket) _peers.value = emptyList()
                    }
                    delay(500)
                }
            } finally {
                if (callback != null) runCatching { manager?.unregisterNetworkCallback(callback) }
            }
        }
        job = worker
    }

    private fun send(s: MulticastSocket, kind: String, address: InetAddress, port: Int, target: String = "") {
        runCatching {
            val bytes = WearSyncCodec.encode(LanAnnouncement(kind = kind, id = id, role = role,
                name = name.take(128).ifBlank { role }, port = advertisedPort, target = target)).toByteArray(Charsets.UTF_8)
            s.send(DatagramPacket(bytes, bytes.size, address, port))
        }
    }

    fun invite(peer: DiscoveredLanPeer) {
        if (role != "phone" || peer.discoveryId.isBlank()) return
        val s = socket ?: return
        scope.launch {
            repeat(3) {
                if (!s.isClosed) runCatching {
                    send(s, "invite", InetAddress.getByName(peer.host), PORT, peer.discoveryId)
                }
                kotlinx.coroutines.delay(250)
            }
        }
    }

    fun clearInvitation() { _invitation.value = null }

    @Synchronized
    fun stop() {
        ++generation
        job?.cancel()
        job = null
        socket?.close()
        socket = null
        _peers.value = emptyList()
        _invitation.value = null
    }

    companion object {
        const val PORT = 18427
        private const val GROUP = "239.255.184.26"
    }
}
