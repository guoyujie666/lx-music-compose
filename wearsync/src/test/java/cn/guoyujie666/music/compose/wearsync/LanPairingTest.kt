package cn.guoyujie666.music.compose.wearsync

import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class LanPairingTest {
    @Test fun bothDevicesDeriveSamePinAndIndependentCredentials() {
        val a = LanPairKeys()
        val b = LanPairKeys()
        val id = "ab".repeat(24)
        val x = a.derive(b.publicKey, id)
        val y = b.derive(a.publicKey, id)
        assertEquals(x, y)
        assertEquals(6, x.code.length)
        assertEquals(64, x.credential.length)
        assertNotEquals(x.credential, x.confirmation)
        assertNotEquals(x, a.derive(b.publicKey, "cd".repeat(24)))
    }

    @Test fun onlyBothApprovalsInstallCredential() {
        var accepted: Pair<String, String>? = null
        val host = LanPairingHost({ "Phone" }, { token, name -> accepted = token to name })
        val watch = LanPairKeys()
        val challenge = host.begin(LanPairRequest("Watch", watch.publicKey))
        val secret = watch.derive(challenge.publicKey, challenge.id)
        assertEquals(secret.code, host.prompt.value!!.code)
        assertEquals("closed", host.status(challenge.id, secret.credential, "accept").state)
        assertEquals("waiting", host.status(challenge.id, secret.confirmation, "accept").state)
        assertNull(accepted)
        host.decide(challenge.id, true)
        assertEquals(secret.credential to "Watch", accepted)
        assertNull(host.prompt.value)
        assertEquals("paired", host.status(challenge.id, secret.confirmation, "accept").state)
    }

    @Test fun backgroundPairingIsRejectedWhenDiscoveryClosed() {
        val host = LanPairingHost({ "Phone" }, { _, _ -> fail("Unexpected pairing") })
        val watch = LanPairKeys()
        host.setAccepting(false)
        assertTrue(runCatching { host.begin(LanPairRequest("Watch", watch.publicKey)) }.isFailure)
        host.setAccepting(true)
        val challenge = host.begin(LanPairRequest("Watch", watch.publicKey))
        val secret = watch.derive(challenge.publicKey, challenge.id)
        host.setAccepting(false)
        assertEquals("closed", host.status(challenge.id, secret.confirmation, "accept").state)
    }

    @Test fun cancelAndExpirationPreventTrustEvenAfterOneSideApproved() {
        var time = 10L
        var accepted = false
        val host = LanPairingHost({ "Phone" }, { _, _ -> accepted = true }, { time })
        val watch = LanPairKeys()
        var request = host.begin(LanPairRequest("Watch", watch.publicKey))
        var secret = watch.derive(request.publicKey, request.id)
        host.decide(request.id, true)
        host.decide(request.id, false)
        assertEquals("closed", host.status(request.id, secret.confirmation, "accept").state)
        request = host.begin(LanPairRequest("Watch", watch.publicKey))
        secret = watch.derive(request.publicKey, request.id)
        host.decide(request.id, true)
        time += 90_001
        assertEquals("closed", host.status(request.id, secret.confirmation, "accept").state)
        assertFalse(accepted)
        assertNull(host.prompt.value)
    }

    @Test fun realHttpPairingDoesNotAuthorizeUntilBothConfirm() = runBlocking {
        val handler = object : WearSyncServerHandler {
            override fun deviceName() = "Phone"
            override suspend fun currentPlaybackState() = RemotePlaybackState()
            override suspend fun handleCommand(command: RemoteControlCommand) = currentPlaybackState()
            override suspend fun buildSyncBundle(strategy: SyncMergeStrategy) = SyncBundlePayload(strategy)
            override suspend fun applyIncomingSyncBundle(bundle: SyncBundlePayload) = true
            override suspend fun resolveProxyUrl(request: ProxyUrlRequest) = ProxyUrlResponse(false)
            override suspend fun listOfflineTracks() = OfflineCatalogResponse()
            override suspend fun findOfflineTrack(trackId: String): File? = null
        }
        lateinit var server: LanCompanionServer
        val host = LanPairingHost(handler::deviceName, { token, _ -> server.installCredential(token) })
        server = LanCompanionServer(handler, "", host)
        val port = server.start(0).getOrThrow()
        try {
            fun client(auth: String) = LanSyncClient({ "127.0.0.1" }, { port }, { auth })
            val watch = LanPairKeys()
            val challenge = client("").beginPairing(LanPairRequest("Watch", watch.publicKey)).getOrThrow()
            val secret = watch.derive(challenge.publicKey, challenge.id)
            assertTrue(client(secret.credential).ping().isFailure)
            host.decide(challenge.id, true)
            assertTrue(client(secret.credential).ping().isFailure)
            assertEquals("paired", client(secret.confirmation).pairingStatus(challenge.id, "accept").getOrThrow().state)
            assertFalse(server.isPeerConnected()) // pairing is not a live connection
            assertTrue(client(secret.credential).ping().getOrThrow().ok)
            assertTrue(server.isPeerConnected())
            assertTrue(client(secret.confirmation).disconnect().isFailure)
            assertTrue(server.isPeerConnected())
            assertTrue(client(secret.credential).disconnect().getOrThrow())
            assertFalse(server.isPeerConnected())
            assertTrue(client(secret.credential).ping().getOrThrow().ok)
            assertTrue(server.isPeerConnected())
            assertTrue(client(secret.confirmation).ping().isFailure)
        } finally {
            server.stop()
        }
    }

    @Test fun presenceLeaseExpiresAndCanBeRenewed() {
        var now = 0L
        val lease = LanPeerPresence { now }
        assertFalse(lease.isConnected())
        lease.record()
        assertTrue(lease.isConnected())
        now += 11_000
        lease.record()
        now += 12_000
        assertTrue(lease.isConnected())
        now++
        assertFalse(lease.isConnected())
        lease.record()
        assertTrue(lease.isConnected())
        lease.clear()
        assertFalse(lease.isConnected())
    }

    @Test fun udpDiscoveryAnnouncesOnlyMetadataAndCanBeDecodedFromRealDatagram() {
        DatagramSocket(0, InetAddress.getLoopbackAddress()).use { receiver ->
            DatagramSocket().use { sender ->
                receiver.soTimeout = 2000
                val announce = LanAnnouncement(kind = "hello", id = "phone1", role = "phone", name = "Phone", port = 18426)
                val raw = WearSyncCodec.encode(announce)
                assertFalse(raw.contains("credential"))
                assertFalse(raw.contains("pairingCode"))
                val bytes = raw.toByteArray()
                sender.send(DatagramPacket(bytes, bytes.size, InetAddress.getLoopbackAddress(), receiver.localPort))
                val packet = DatagramPacket(ByteArray(2048), 2048)
                receiver.receive(packet)
                val received = WearSyncCodec.decode<LanAnnouncement>(String(packet.data, 0, packet.length))
                assertTrue(received.valid())
                assertEquals(announce, received)
                assertFalse(received.copy(port = 0).valid())
                assertFalse(received.copy(role = "unknown").valid())
                assertFalse(received.copy(protocol = "other").valid())
                assertEquals("phone1", received.peerFor("watch1", "watch", packet.address)?.discoveryId)
                assertNull(received.peerFor("phone1", "phone", packet.address))
                val invite = received.copy(kind = "invite", target = "watch1")
                assertNotNull(invite.peerFor("watch1", "watch", packet.address))
                assertNull(invite.peerFor("watch2", "watch", packet.address))
                val watch = received.copy(id = "watch1", role = "watch", name = "Watch", port = 18427)
                assertNotNull(watch.peerFor("phone1", "phone", packet.address))
                assertNull(watch.copy(kind = "invite", target = "phone1").peerFor("phone1", "phone", packet.address))
            }
        }
    }
}
