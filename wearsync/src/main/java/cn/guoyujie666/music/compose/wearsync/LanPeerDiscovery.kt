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
import java.net.Socket
import java.net.ServerSocket
import kotlinx.coroutines.coroutineScope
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

class LanPeerDiscovery(context: Context, private val role: String, private val nameProvider: () -> String) {
    private val app = context.applicationContext
    private val id = UUID.randomUUID().toString()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    @Volatile private var generation = 0L
    @Volatile private var socket: MulticastSocket? = null
    @Volatile private var advertisedPort = 0
    @Volatile private var listener: ServerSocket? = null
    @Volatile private var outboundWifi: Network? = null
    private val seen = mutableMapOf<String, Pair<DiscoveredLanPeer, Long>>()
    private val _localAddress = MutableStateFlow("")
    val localAddress = _localAddress.asStateFlow()
    private fun announce(kind: String = "hello", target: String = "") =
        LanAnnouncement(kind = kind, id = id, role = role, name = cleanLanDeviceName(nameProvider()) ?: role,
            port = advertisedPort, target = target)

    @Synchronized private fun observe(ticket: Long, peer: DiscoveredLanPeer) {
        if (generation != ticket) return
        if (seen.size < 64 || seen.containsKey(peer.discoveryId)) {
            seen[peer.discoveryId] = peer to android.os.SystemClock.elapsedRealtime()
        }
        publish(ticket)
    }
    @Synchronized private fun publish(ticket: Long) {
        if (generation != ticket) return
        seen.entries.removeAll { android.os.SystemClock.elapsedRealtime() - it.value.second > 24000 }
        _peers.value = seen.values.map { it.first }.sortedBy { it.name }
    }
    @Synchronized private fun inbound(ticket: Long, msg: LanAnnouncement, peer: DiscoveredLanPeer) {
        if (generation != ticket) return
        observe(ticket, peer)
        if (msg.kind == "invite" && role == "watch") _invitation.value = peer
    }
    private val _peers = MutableStateFlow<List<DiscoveredLanPeer>>(emptyList())
    val peers: StateFlow<List<DiscoveredLanPeer>> = _peers.asStateFlow()
    private val _invitation = MutableStateFlow<DiscoveredLanPeer?>(null)
    val invitation: StateFlow<DiscoveredLanPeer?> = _invitation.asStateFlow()

    @Synchronized
    fun start(port: Int) {
        advertisedPort = port
        if (job?.isActive == true) return
        seen.clear()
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
            fun currentWifi(): Network? = manager?.allNetworks?.filter {
                val caps = manager.getNetworkCapabilities(it)
                caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true &&
                    !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
            }?.firstOrNull { network ->
                manager.getLinkProperties(network)?.linkAddresses?.any {
                    it.address is Inet4Address && it.address.isLanAddress()
                } == true
            }
            try {
                coroutineScope {
                    // TCP remains operational even if the router/ROM drops all UDP multicast.
                    launch {
                        while (isActive && generation == ticket) {
                            try {
                                LanUnicastDiscovery.listen(PORT).use { server ->
                                    synchronized(this@LanPeerDiscovery) {
                                        if (generation != ticket) return@use
                                        listener = server
                                    }
                                    LanUnicastDiscovery.serve(server, { announce() }) { msg, peer -> inbound(ticket, msg, peer) }
                                }
                            } catch (_: java.io.IOException) { }
                            delay(1000)
                        }
                    }
                    launch {
                        while (isActive && generation == ticket) {
                            val wifi = currentWifi()
                            outboundWifi = wifi
                            val links = wifi?.let { manager?.getLinkProperties(it)?.linkAddresses }
                            val candidates = if (links != null) links.mapNotNull { link ->
                                (link.address as? Inet4Address)?.let { it to link.prefixLength }
                            } else runCatching {
                                NetworkInterface.getNetworkInterfaces().toList().filter {
                                    it.isUp && !it.isLoopback && !it.isPointToPoint &&
                                        (it.name.startsWith("wlan") || it.name.startsWith("wifi") || it.name.startsWith("eth"))
                                }.flatMap { nic -> nic.interfaceAddresses.mapNotNull { a ->
                                    (a.address as? Inet4Address)?.let { it to a.networkPrefixLength.toInt() }
                                } }
                            }.getOrDefault(emptyList())
                            val local = candidates.filter { (ip, _) -> ip.isLanAddress() && !ip.isLoopbackAddress }.take(2)
                            if (generation != ticket) break
                            _localAddress.value = local.firstOrNull()?.first?.hostAddress.orEmpty()
                            // Probe only hosts within our actual Wi-Fi/Ethernet subnet.
                            // Bind the source address as well when Android's Network is unavailable.
                            for ((ip, prefix) in local) {
                                val factory = { wifi?.socketFactory?.createSocket()
                                    ?: Socket().apply { bind(InetSocketAddress(ip, 0)) } }
                                val hosts = LanUnicastDiscovery.subnetHosts(ip, prefix)
                                val known = _peers.value.map { it.host }.toSet()
                                LanUnicastDiscovery.scan(hosts.filter { it.hostAddress in known }, PORT, announce(), factory) { observe(ticket, it) }
                                publish(ticket)
                                // Always allow a sweep when no device has been heard recently.
                                if (_peers.value.isEmpty()) {
                                    LanUnicastDiscovery.scan(hosts, PORT, announce(), factory) { observe(ticket, it) }
                                }
                            }
                            publish(ticket)
                            delay(if (local.isEmpty()) 1000 else 5000)
                        }
                    }
                while (isActive && generation == ticket) {
                    val wifi = currentWifi()
                    val iface = wifi?.let { manager?.getLinkProperties(it)?.interfaceName }
                        ?.let { runCatching { NetworkInterface.getByName(it) }.getOrNull() }
                    val interfaces = if (iface != null) listOf(iface) else runCatching {
                        NetworkInterface.getNetworkInterfaces().toList().filter {
                            it.isUp && !it.isLoopback && !it.isPointToPoint &&
                                (it.name.startsWith("wlan") || it.name.startsWith("wifi") || it.name.startsWith("eth")) &&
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
                                        inbound(ticket, msg, peer)
                                        if (msg.kind == "hello") send(s, "reply", packet.address, packet.port, msg.id)
                                    }
                                } catch (_: SocketTimeoutException) {
                                    // Regular heartbeat and peer expiry.
                                }
                                publish(ticket)
                            }
                        }
                    } catch (_: java.io.IOException) {
                        // NSD is retained as a separate fallback on the watch.
                    } finally {
                        if (generation == ticket) socket = null
                        runCatching { if (lock?.isHeld == true) lock.release() }
                    }
                    delay(500)
                }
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
                name = cleanLanDeviceName(nameProvider()) ?: role, port = advertisedPort, target = target)).toByteArray(Charsets.UTF_8)
            s.send(DatagramPacket(bytes, bytes.size, address, port))
        }
    }

    fun invite(peer: DiscoveredLanPeer) {
        if (role != "phone" || peer.discoveryId.isBlank()) return
        val ticket = generation
        scope.launch {
            val address = runCatching { InetAddress.getByName(peer.host) }.getOrNull() ?: return@launch
            val wifi = outboundWifi
            if (generation != ticket) return@launch
            val confirmed = LanUnicastDiscovery.probe(address, PORT, announce("invite", peer.discoveryId)) {
                wifi?.socketFactory?.createSocket() ?: Socket().apply {
                    _localAddress.value.takeIf(String::isNotBlank)?.let { bind(InetSocketAddress(it, 0)) }
                }
            }
            if (confirmed != null || generation != ticket) return@launch
            val s = socket ?: return@launch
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
        runCatching { listener?.close() }
        listener = null
        outboundWifi = null
        seen.clear()
        _localAddress.value = ""
        _peers.value = emptyList()
        _invitation.value = null
    }

    companion object {
        const val PORT = 18427
        private const val GROUP = "239.255.184.26"
    }
}
