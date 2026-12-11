package cn.guoyujie666.music.compose.wearsync

import cn.guoyujie666.music.compose.core.model.KnownSources
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.MusicInfoMetaOnline
import cn.guoyujie666.music.compose.core.model.UserApiInfo
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WearSyncProtocolAndLanTest {

    @Test
    fun pairingCodeValidationAndChunkReassemblyVerifySha256() {
        val code = WearSyncCodec.generatePairingCode()
        assertTrue(WearSyncCodec.isValidPairingCode(code))
        assertFalse(WearSyncCodec.isValidPairingCode("12345"))
        assertFalse(WearSyncCodec.isValidPairingCode("12ab56"))

        val payload = ByteArray(110_000) { (it * 31 % 251).toByte() }
        val chunks = WearSyncCodec.splitAudioIntoChunks("t1", "demo.mp3", payload, chunkSize = 32_768)
        assertEquals(4, chunks.size)

        val assembler = AudioChunkAssembler("t1", "demo.mp3", chunks.size, chunks.first().sha256Hex)
        chunks.reversed().forEach { assertTrue(assembler.accept(it)) }
        assertTrue(assembler.isComplete)
        assertEquals(1f, assembler.progress, 0.001f)
        val restored = assembler.assembleAndVerify().getOrThrow()
        assertArrayEquals(payload, restored)

        val corrupted = AudioChunkAssembler("t1", "demo.mp3", chunks.size, "00000000")
        chunks.forEach { corrupted.accept(it) }
        assertTrue(corrupted.assembleAndVerify().isFailure)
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
        val offlineAudio = ByteArray(75_000) { (it % 127).toByte() }
        val offlineDesc = OfflineTrackDescriptor(
            id = "off_1",
            fileName = "Blue Hour - LX Sessions.mp3",
            title = "Blue Hour",
            artist = "LX Sessions",
            sizeBytes = offlineAudio.size.toLong(),
            sha256Hex = WearSyncCodec.sha256Hex(offlineAudio),
        )

        val handler = object : WearSyncServerHandler {
            override fun deviceName(): String = "TestPhone"
            override fun currentPlaybackState(): RemotePlaybackState = state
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

            override suspend fun readOfflineTrackBytes(trackId: String): Pair<OfflineTrackDescriptor, ByteArray>? =
                if (trackId == offlineDesc.id) offlineDesc to offlineAudio else null
        }

        val server = LanCompanionServer(handler, initialPairingCode = "654321")
        val boundPort = server.start(port = 0).getOrThrow()
        try {
            // Wrong pairing code must be rejected with HTTP 401
            val badClient = LanSyncClient({ "127.0.0.1" }, { boundPort }, { "000000" })
            assertTrue(badClient.ping().isFailure)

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
            val transferred = client.fetchOfflineAudioChunks("off_1") { lastProgress = it }.getOrThrow()
            assertEquals(1f, lastProgress, 0.001f)
            assertArrayEquals(offlineAudio, transferred)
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
}
