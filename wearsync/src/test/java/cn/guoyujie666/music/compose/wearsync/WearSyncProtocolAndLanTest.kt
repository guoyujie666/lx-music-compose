package cn.guoyujie666.music.compose.wearsync

import cn.guoyujie666.music.compose.core.model.KnownSources
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.MusicInfoMetaOnline
import cn.guoyujie666.music.compose.core.model.UserApiInfo
import java.io.DataInputStream
import java.io.File
import java.io.RandomAccessFile
import java.net.InetAddress
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WearSyncProtocolAndLanTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun pairingCodeValidation() {
        val code = WearSyncCodec.generatePairingCode()
        assertTrue(WearSyncCodec.isValidPairingCode(code))
        assertFalse(WearSyncCodec.isValidPairingCode("12345"))
        assertFalse(WearSyncCodec.isValidPairingCode("12ab56"))
    }

    @Test
    fun invalidDestinationsAndInsufficientSpaceDoNotStartReading(): Unit = runBlocking {
        val directory = temp.newFolder()
        val track = OfflineTrackDescriptor("t", "valid.mp3", "Title", "", 123L)
        var requests = 0
        for (invalid in listOf(
            track.copy(fileName = "../other.mp3"),
            track.copy(sizeBytes = 0),
            track.copy(sizeBytes = directory.usableSpace + 1),
        )) {
            val result = runCatching {
                receiveAudio(invalid, directory, {}) { requests++; error("unexpected request") }
            }
            assertTrue(result.isFailure)
        }
        assertEquals(0, requests)
        assertTrue(directory.listFiles()!!.isEmpty())
    }

    @Test
    fun rpcReadsOneChunkAtATimeAndPreservesAnExistingFileOnFailure(): Unit = runBlocking {
        val bytes = ByteArray(110_000) { (it * 31 % 251).toByte() }
        val file = temp.newFile("音 乐.mp3").apply { writeBytes(bytes) }
        val track = OfflineTrackDescriptor("t1", file.name, "Demo", "", file.length(), WearSyncCodec.sha256Hex(bytes))
        val directory = temp.newFolder()
        var lookups = 0
        val provider = AudioChunkProvider { lookups++; file }
        val restored = receiveAudio(track, directory, {}) { index ->
            val chunk = provider.chunk(AudioChunkRequest(track.id, index))
            assertTrue(chunk.base64Data.length <= 65536)
            WearSyncCodec.decode<AudioChunkPayload>(WearSyncCodec.encode(chunk))
        }
        assertEquals(1, lookups)
        assertArrayEquals(bytes, restored.readBytes())

        val source = OfflineAudioSource(track.id, file)
        val legacy = java.io.ByteArrayOutputStream().also { source.writeJson(it) }
        assertEquals(source.jsonLength(), legacy.size().toLong())
        val chunks = WearSyncCodec.decode<List<AudioChunkPayload>>(legacy.toString("UTF-8"))
        assertEquals(3, chunks.size)
        assertEquals(source.chunk(1), chunks[1])
        restored.writeText("previous")
        for (failure in listOf("corrupted", "out-of-order", "truncated")) {
            val result = runCatching {
                receiveAudio(track, directory, {}) { index ->
                    when (failure) {
                        "corrupted" -> chunks[index].copy(base64Data = "AAAA" + chunks[index].base64Data.drop(4))
                        "out-of-order" -> chunks.last()
                        else -> if (index == 1) error("Disconnected") else chunks[index]
                    }
                }
            }
            assertTrue(result.isFailure)
            assertEquals("previous", restored.readText())
            assertEquals(listOf(restored), directory.listFiles()!!.toList())
        }
    }

    @Test
    fun lanServerAndClientCompleteFullLoopbackFlowWithPairingAuth(): Unit = runBlocking {
        var state = RemotePlaybackState(
            currentTrack = RemoteTrackSnapshot("wy_1", "Blue Hour", "LX Sessions", source = KnownSources.WY),
            isPlaying = false,
            positionMs = 15_000L,
            durationMs = 210_000L,
            volumePercent = 65,
        )
        var receivedBundle: SyncBundlePayload? = null
        val trial = List(177) { i ->
            MusicInfo("wy_$i", "Track $i", "Artist", KnownSources.WY,
                meta = MusicInfoMetaOnline(songId = i.toString(), albumName = "Album"))
        }
        val offlineAudio = ByteArray(75_000) { (it % 127).toByte() }
        val offlineDesc = OfflineTrackDescriptor(
            id = "off_1",
            fileName = "Blue Hour - LX Sessions.mp3",
            title = "Blue Hour",
            artist = "LX Sessions",
            sizeBytes = offlineAudio.size.toLong(),
            sha256Hex = WearSyncCodec.sha256Hex(offlineAudio),
        )

        val source = temp.newFile(offlineDesc.fileName).apply { writeBytes(offlineAudio) }
        val handler = object : WearSyncServerHandler {
            override fun deviceName(): String = "TestPhone"
            override suspend fun currentPlaybackState(): RemotePlaybackState = state
            override suspend fun handleCommand(command: RemoteControlCommand): RemotePlaybackState {
                state = when (command.action) {
                    RemoteControlCommand.ACTION_TOGGLE_PLAY -> state.copy(isPlaying = !state.isPlaying)
                    RemoteControlCommand.ACTION_SET_VOLUME -> state.copy(volumePercent = command.intArg)
                    RemoteControlCommand.ACTION_SEEK_TO -> state.copy(positionMs = command.longArg)
                    else -> state
                }
                return state
            }

            override suspend fun buildSyncBundle(strategy: SyncMergeStrategy): SyncBundlePayload =
                SyncBundlePayload(
                    strategy = strategy,
                    defaultList = trial,
                    loveList = listOf(
                        MusicInfo(
                            id = "wy_1",
                            name = "Blue Hour",
                            singer = "LX Sessions",
                            source = KnownSources.WY,
                            meta = MusicInfoMetaOnline(songId = "wy_1", albumName = "Midnight"),
                        ),
                    ),
                    customScripts = listOf(
                        UserApiSyncScript(
                            info = UserApiInfo(id = "api_1", name = "TestCustom", version = "1.0.0"),
                            scriptContent = "// user script",
                        ),
                    ),
                )

            override suspend fun applyIncomingSyncBundle(bundle: SyncBundlePayload): Boolean {
                receivedBundle = bundle
                return true
            }

            override suspend fun resolveProxyUrl(request: ProxyUrlRequest): ProxyUrlResponse =
                ProxyUrlResponse(ok = true, url = "https://cdn.example.com/${request.song.id}.mp3", resolvedSong = request.song)

            override suspend fun listOfflineTracks(): OfflineCatalogResponse =
                OfflineCatalogResponse(listOf(offlineDesc))

            override suspend fun findOfflineTrack(trackId: String): File? = source.takeIf { trackId == offlineDesc.id }
        }

        val server = LanCompanionServer(handler, initialPairingCode = "654321")
        val boundPort = server.start(port = 0).getOrThrow()
        try {
            // Wrong pairing code must be rejected with HTTP 401
            val badClient = LanSyncClient({ "127.0.0.1" }, { boundPort }, { "000000" })
            assertTrue(badClient.ping().isFailure)
            val wrongCode = verifyWearPeer(WearTransportKind.Lan, BluetoothRfcommTransport(), badClient)
            assertTrue(wrongCode.isFailure)
            assertTrue(wrongCode.exceptionOrNull()?.message.orEmpty().contains("配对码"))

            // Valid 6-digit pairing code succeeds for all RPCs
            val client = LanSyncClient({ "127.0.0.1" }, { boundPort }, { "654321" })
            assertTrue(client.isAvailable())
            val ping = client.ping().getOrThrow()
            assertTrue(ping.ok)
            assertEquals("TestPhone", ping.deviceName)

            val toggled = client.sendCommand(RemoteControlCommand(RemoteControlCommand.ACTION_TOGGLE_PLAY)).getOrThrow()
            assertTrue(toggled.isPlaying)

            val vol = client.sendCommand(RemoteControlCommand(RemoteControlCommand.ACTION_SET_VOLUME, intArg = 85)).getOrThrow()
            assertEquals(85, vol.volumePercent)

            val pulled = client.pullSyncBundle(SyncMergeStrategy.Merge).getOrThrow()
            assertEquals(trial, pulled.defaultList)
            assertEquals(1, pulled.loveList.size)
            assertEquals("TestCustom", pulled.customScripts.first().info.name)

            assertTrue(client.pushSyncBundle(pulled.copy(strategy = SyncMergeStrategy.Overwrite)).getOrThrow())
            assertEquals(SyncMergeStrategy.Overwrite, receivedBundle?.strategy)

            val proxy = client.requestProxyUrl(
                ProxyUrlRequest(pulled.loveList.first(), "320k"),
            ).getOrThrow()
            assertTrue(proxy.ok)
            assertEquals("https://cdn.example.com/wy_1.mp3", proxy.url)

            val catalog = client.fetchOfflineCatalog().getOrThrow()
            assertEquals(1, catalog.items.size)

            var lastProgress = 0f
            val dest = temp.newFolder()
            val transferred = client.fetchOfflineAudioChunks(offlineDesc, dest) { lastProgress = it }.getOrThrow()
            assertEquals(1f, lastProgress, 0.001f)
            assertArrayEquals(offlineAudio, transferred.readBytes())

            // 49 MiB exceeds the previous 64 MiB JSON limit after Base64 encoding.
            RandomAccessFile(source, "rw").use { it.setLength(49L * 1024 * 1024) }
            val large = offlineDesc.copy(sizeBytes = source.length(), sha256Hex = "")
            var updates = 0
            val largeFile = client.fetchOfflineAudioChunks(large, dest) { updates++ }.getOrThrow()
            assertTrue(updates > 1000)
            assertEquals(large.sizeBytes, largeFile.length())
            DataInputStream(source.inputStream()).use { original ->
                DataInputStream(largeFile.inputStream()).use { copy ->
                    val expected = ByteArray(64 * 1024)
                    val actual = ByteArray(expected.size)
                    repeat(49 * 16) {
                        original.readFully(expected)
                        copy.readFully(actual)
                        assertTrue(expected.contentEquals(actual))
                    }
                }
            }

            val nextCode = server.regeneratePairingCode()
            assertTrue(client.ping().isFailure)
            val paired = LanSyncClient({ "127.0.0.1" }, { boundPort }, { nextCode })
            assertEquals("TestPhone", paired.ping().getOrThrow().deviceName)
        } finally {
            server.stop()
        }
    }

    @Test
    fun selectActiveTransportFallsBackToLanWhenDataLayerUnavailable(): Unit = runBlocking {
        val unavailableDl = BluetoothRfcommTransport() // isAvailable == false
        val fakeLan = LanSyncClient({ "192.168.1.20" }, { 18426 }, { "123456" })
        val autoSelected = selectActiveTransport(WearTransportKind.Auto, unavailableDl, fakeLan)
        assertEquals(WearTransportKind.Lan, autoSelected?.kind)

        val forcedDl = selectActiveTransport(WearTransportKind.DataLayer, unavailableDl, fakeLan)
        assertNull(forcedDl)
    }

    @Test
    fun autoUsesActualHandshakeAndForcedChannelsNeverFallBack(): Unit = runBlocking {
        val attempted = mutableListOf<WearTransportKind>()
        fun peer(channel: WearTransportKind, response: Result<PingResponse>) =
            object : WearPeerTransport by BluetoothRfcommTransport() {
                override val kind = channel
                override suspend fun isAvailable() = true
                override suspend fun ping(): Result<PingResponse> {
                    attempted += channel
                    return response
                }
            }
        val dl = WearTransportKind.DataLayer
        val lan = WearTransportKind.Lan
        val valid = Result.success(PingResponse(true, "Phone"))
        val phone = peer(lan, valid)
        for (response in listOf(
            Result.failure(IllegalStateException("No RPC listener")),
            Result.success(PingResponse(false)),
            Result.success(PingResponse(true, protocolVersion = PingResponse.PROTOCOL_VERSION + 1)),
        )) {
            val stale = peer(dl, response)
            attempted.clear()
            val verified = verifyWearPeer(WearTransportKind.Auto, stale, phone).getOrThrow()
            assertEquals(phone, verified.transport)
            assertEquals(listOf(dl, lan), attempted)
            attempted.clear()
            assertTrue(verifyWearPeer(dl, stale, phone).isFailure)
            assertEquals(listOf(dl), attempted)
        }
        attempted.clear()
        val ready = peer(dl, valid)
        assertEquals(ready, verifyWearPeer(WearTransportKind.Auto, ready, phone).getOrThrow().transport)
        assertEquals(listOf(dl), attempted)
        attempted.clear()
        assertEquals(phone, verifyWearPeer(lan, ready, phone).getOrThrow().transport)
        assertEquals(listOf(lan), attempted)
    }

    @Test
    fun lanPairingDoesNotSendCodesToPublicOrMulticastAddresses() {
        for (address in listOf("192.168.1.3", "10.0.0.5", "172.16.1.10", "fd12::7", "fe80::3")) {
            assertTrue(address, InetAddress.getByName(address).isLanAddress())
        }
        for (address in listOf("203.0.113.7", "0.0.0.0", "224.0.0.1", "2001:db8::3", "ff02::1")) {
            assertFalse(address, InetAddress.getByName(address).isLanAddress())
        }
    }
}
