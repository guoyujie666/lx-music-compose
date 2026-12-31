package cn.guoyujie666.music.compose.wearsync

import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore

/** Direct registration fallback, independent of multicast and Android NSD.
 * Separate TCP port, bounded framed metadata only. Pairing still requires the
 * existing authenticated confirmation flow; discovery does not grant access.
 */
internal object LanUnicastDiscovery {
    private const val MAGIC = 0x4C584431 // LXD1
    private const val MAX_BYTES = 2048
    private const val TIMEOUT = 500
    private const val CONCURRENCY = 40

    // Never walk outside the actual network; cap large networks at the local /24.
    fun subnetHosts(local: Inet4Address, prefix: Int): List<Inet4Address> {
        if (!local.isLanAddress() || local.isLoopbackAddress || prefix !in 1..30) return emptyList()
        val ip = local.address.fold(0L) { a, b -> (a shl 8) or (b.toLong() and 255) }
        val bits = maxOf(prefix, 24)
        val mask = (0xffffffffL shl (32 - bits)) and 0xffffffffL
        val base = ip and mask
        val fullMask = (0xffffffffL shl (32 - prefix)) and 0xffffffffL
        val fullNetwork = ip and fullMask
        val fullBroadcast = fullNetwork or (fullMask xor 0xffffffffL)
        val count = 1 shl (32 - bits)
        // On prefixes < /24 the .0 and .255 addresses may be valid hosts.
        val start = if (prefix < 24) 0 else 1
        val end = if (prefix < 24) count else count - 1
        return (start until end).map { base + it }.filter { it != ip && it != fullNetwork && it != fullBroadcast }.map {
            InetAddress.getByAddress(ByteArray(4) { j -> (it shr ((3-j)*8)).toByte() }) as Inet4Address
        }.filter { it.isLanAddress() }
    }

    fun listen(port: Int): ServerSocket = ServerSocket().let { server ->
        try {
            server.reuseAddress = true
            server.bind(InetSocketAddress(port))
            server.soTimeout = TIMEOUT
            server
        } catch (e: Exception) {
            runCatching { server.close() }
            throw e
        }
    }

    private fun write(socket: Socket, message: LanAnnouncement) {
        val bytes = WearSyncCodec.encode(message).toByteArray(Charsets.UTF_8)
        require(bytes.size in 1..MAX_BYTES)
        DataOutputStream(socket.getOutputStream()).apply {
            writeInt(MAGIC)
            writeShort(bytes.size)
            write(bytes)
            flush()
        }
    }

    private fun read(socket: Socket): LanAnnouncement {
        val input = DataInputStream(socket.getInputStream())
        require(input.readInt() == MAGIC)
        val length = input.readUnsignedShort()
        require(length in 1..MAX_BYTES)
        val bytes = ByteArray(length).also { input.readFully(it) }
        return WearSyncCodec.decode<LanAnnouncement>(String(bytes, Charsets.UTF_8)).also { require(it.valid()) }
    }

    /** Accept an opposite-role register/invite, derive host from socket, not payload. */
    fun accept(client: Socket, local: LanAnnouncement, observe: (LanAnnouncement, DiscoveredLanPeer) -> Unit) {
        client.use {
            client.soTimeout = TIMEOUT
            val remote = read(client)
            require(remote.kind != "reply")
            val peer = remote.peerFor(local.id, local.role, client.inetAddress) ?: return
            write(client, local.copy(kind = "reply", target = remote.id))
            observe(remote, peer)
        }
    }

    fun probe(address: InetAddress, port: Int, local: LanAnnouncement, socketFactory: () -> Socket): DiscoveredLanPeer? =
        runCatching {
            require(address.isLanAddress())
            socketFactory().use { socket ->
                socket.connect(InetSocketAddress(address, port), TIMEOUT)
                socket.soTimeout = TIMEOUT
                write(socket, local)
                val reply = read(socket)
                if (reply.kind != "reply" || reply.target != local.id ||
                    (local.target.isNotBlank() && reply.id != local.target)) null
                else reply.peerFor(local.id, local.role, socket.inetAddress)
            }
        }.getOrNull()

    suspend fun scan(addresses: List<InetAddress>, port: Int, local: LanAnnouncement,
                     socketFactory: () -> Socket, observe: (DiscoveredLanPeer) -> Unit) = coroutineScope {
        // Fixed number of active sockets, not one thread per host.
        val groups = addresses.distinct().chunked(CONCURRENCY)
        for (batch in groups) {
            batch.map { address ->
                async(Dispatchers.IO) {
                    probe(address, port, local, socketFactory)?.let(observe)
                }
            }.awaitAll()
        }
    }

    suspend fun serve(listener: ServerSocket, local: () -> LanAnnouncement,
                       observe: (LanAnnouncement, DiscoveredLanPeer) -> Unit) = coroutineScope {
        val permits = Semaphore(12)
        while (isActive && !listener.isClosed) {
            val socket = try { listener.accept() } catch (_: java.net.SocketTimeoutException) { continue }
                catch (_: java.io.IOException) { break }
            if (!permits.tryAcquire()) {
                socket.close()
                continue
            }
            launch(Dispatchers.IO) {
                try { runCatching { accept(socket, local(), observe) } }
                finally { runCatching { socket.close() }; permits.release() }
            }
        }
    }
}
