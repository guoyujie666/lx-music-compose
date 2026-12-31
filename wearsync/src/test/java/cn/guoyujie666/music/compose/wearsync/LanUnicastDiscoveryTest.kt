package cn.guoyujie666.music.compose.wearsync

import java.net.Inet4Address
import java.net.InetAddress
import java.net.Socket
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class LanUnicastDiscoveryTest {
    private val phone = LanAnnouncement(kind = "hello", id = "phone", role = "phone", name = "Phone", port = 18426)
    private val watch = LanAnnouncement(kind = "hello", id = "watch", role = "watch", name = "Watch", port = 18427)

    @Test fun scanRespectsSubnetAndCapsWideNetworks() {
        fun hosts(ip: String, prefix: Int) = LanUnicastDiscovery.subnetHosts(
            InetAddress.getByName(ip) as Inet4Address, prefix).map { it.hostAddress }
        assertEquals(setOf("192.168.31.5", "192.168.31.6") - "192.168.31.5", hosts("192.168.31.5", 30).toSet())
        assertEquals(253, hosts("192.168.31.14", 24).size)
        assertEquals(255, hosts("192.168.31.14", 16).size)
        assertTrue(hosts("192.168.31.14", 16).all { it.startsWith("192.168.31.") })
        assertTrue(hosts("127.0.0.1", 24).isEmpty())
        assertTrue(hosts("192.168.31.14", 32).isEmpty())
        assertTrue(hosts("8.8.8.8", 24).isEmpty())
    }

    @Test fun realTcpRegisterDiscoverBothWaysWithoutUdp() = runBlocking {
        LanUnicastDiscovery.listen(0).use { server ->
            val inbound = CompletableDeferred<DiscoveredLanPeer>()
            val job = launch(Dispatchers.IO) {
                LanUnicastDiscovery.serve(server, { phone }) { _, peer -> inbound.complete(peer) }
            }
            try {
                val results = mutableListOf<DiscoveredLanPeer>()
                LanUnicastDiscovery.scan(listOf(InetAddress.getByName("127.0.0.1")), server.localPort,
                    watch, ::Socket) { results.add(it) }
                assertEquals("phone", results.single().discoveryId)
                assertEquals(18426, results.single().port)
                assertEquals("watch", withTimeout(2000) { inbound.await() }.discoveryId)
                assertNull(LanUnicastDiscovery.probe(InetAddress.getLoopbackAddress(), server.localPort, phone, ::Socket))
            } finally { server.close(); job.cancelAndJoin() }
        }
    }

    @Test fun targetedPhoneInviteRequiresMatchingWatchAndDoesNotPair() = runBlocking {
        LanUnicastDiscovery.listen(0).use { server ->
            val inbound = CompletableDeferred<LanAnnouncement>()
            val job = launch(Dispatchers.IO) {
                LanUnicastDiscovery.serve(server, { watch }) { msg, _ -> inbound.complete(msg) }
            }
            try {
                val host = InetAddress.getLoopbackAddress()
                assertNull(LanUnicastDiscovery.probe(host, server.localPort, phone.copy(kind = "invite", target = "other"), ::Socket))
                assertFalse(inbound.isCompleted)
                val reply = LanUnicastDiscovery.probe(host, server.localPort, phone.copy(kind = "invite", target = "watch"), ::Socket)
                assertEquals("watch", reply?.discoveryId)
                assertEquals("invite", withTimeout(2000) { inbound.await() }.kind)
            } finally { server.close(); job.cancelAndJoin() }
        }
    }
}
