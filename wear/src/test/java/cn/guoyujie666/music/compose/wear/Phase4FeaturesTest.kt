package cn.guoyujie666.music.compose.wear

import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.ProviderInfo
import android.database.MatrixCursor
import android.net.Uri
import android.provider.MediaStore
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.wear.protolayout.DeviceParametersBuilders
import androidx.work.NetworkType
import cn.guoyujie666.music.compose.core.event.EventBus
import cn.guoyujie666.music.compose.core.lyric.LrcParser
import cn.guoyujie666.music.compose.core.model.KnownQualities
import cn.guoyujie666.music.compose.core.model.KnownSources
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.MusicInfoMetaLocal
import cn.guoyujie666.music.compose.core.model.MusicInfoMetaOnline
import cn.guoyujie666.music.compose.core.music.AggregateSearch
import cn.guoyujie666.music.compose.core.music.DownloadManager
import cn.guoyujie666.music.compose.core.music.SourceRegistry
import cn.guoyujie666.music.compose.core.music.sources.KgSource
import cn.guoyujie666.music.compose.core.music.sources.KwSource
import cn.guoyujie666.music.compose.core.music.sources.MgSource
import cn.guoyujie666.music.compose.core.music.sources.TxSource
import cn.guoyujie666.music.compose.core.music.sources.WySource
import cn.guoyujie666.music.compose.core.storage.StandardMusicStorage
import cn.guoyujie666.music.compose.core.userapi.UserApiManager
import cn.guoyujie666.music.compose.wear.download.WearDownloadController
import cn.guoyujie666.music.compose.wear.download.WearDownloadedFile
import cn.guoyujie666.music.compose.wear.download.WearDownloadPolicy
import cn.guoyujie666.music.compose.wear.download.WearEnqueueDownloadResult
import cn.guoyujie666.music.compose.wear.lyrics.WearLyricsController
import cn.guoyujie666.music.compose.wear.lyrics.WearMultiSourceLyricEngine
import cn.guoyujie666.music.compose.wear.download.WearPlaybackCacheManager
import cn.guoyujie666.music.compose.wear.download.buildDownloadConstraints
import cn.guoyujie666.music.compose.wear.download.formatStorageBytes
import cn.guoyujie666.music.compose.wear.download.parseDownloadedFileName
import cn.guoyujie666.music.compose.wear.download.qualityExtension
import cn.guoyujie666.music.compose.wear.download.sanitizeDownloadFileName
import cn.guoyujie666.music.compose.wear.system.LxWearTileSnapshot
import cn.guoyujie666.music.compose.wear.system.LxWearTileTrack
import cn.guoyujie666.music.compose.wear.system.WearOngoingActivityHelper
import cn.guoyujie666.music.compose.wear.system.buildLxWearTileLayout
import cn.guoyujie666.music.compose.wear.userapi.WearUserApiController
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class Phase4FeaturesTest {

    @Test
    fun sanitizeAndParseDownloadFileNamesHandleIllegalCharsAndQualityExt() {
        assertEquals("mp3", qualityExtension(KnownQualities._128K))
        assertEquals("mp3", qualityExtension(KnownQualities._320K))
        assertEquals("flac", qualityExtension(KnownQualities.FLAC))
        assertEquals("flac", qualityExtension(KnownQualities.FLAC_24BIT))

        val fileName = sanitizeDownloadFileName("Blue:Hour/Mix*", "LX?Sessions", "flac")
        assertEquals("Blue_Hour_Mix_ - LX_Sessions.flac", fileName)
        assertEquals("Blue_Hour_Mix_" to "LX_Sessions", parseDownloadedFileName(fileName))
        assertEquals("SoloTrack" to "", parseDownloadedFileName("SoloTrack.mp3"))

        val longPrefix = "A".repeat(75)
        val firstLong = sanitizeDownloadFileName("${longPrefix}_One", "Artist", "mp3")
        val secondLong = sanitizeDownloadFileName("${longPrefix}_Two", "Artist", "mp3")
        assertNotEquals(firstLong, secondLong)
        assertTrue(firstLong.endsWith(".mp3"))
        assertTrue(secondLong.endsWith(".mp3"))
    }

    @Test
    @Config(sdk = [28])
    fun standardMusicStoragePublishesListsAndDeletesInPublicMusicDirectory() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val storage = StandardMusicStorage(context)
        val staged = java.io.File(storage.stagingDir("test_stage"), "sample.mp3")
        staged.writeBytes(ByteArray(256) { 0x42 })
        val legacyDir = java.io.File(context.filesDir, "legacy_test_downloads").apply { mkdirs() }
        val legacyOnly = java.io.File(legacyDir, "Legacy Track - Old Artist.mp3").apply {
            writeBytes(ByteArray(128) { 0x24 })
        }
        try {
            val entry = storage.publishAudioFile(
                stagedFile = staged,
                displayName = "Standard Track - Artist.mp3",
                title = "Standard Track",
                artist = "Artist",
            )
            assertTrue(entry.locator.contains("LX Music"))
            assertTrue(storage.exists("Standard Track - Artist.mp3"))
            val listed = storage.listStoredAudio(listOf(legacyDir))
            assertTrue(listed.any { it.displayName == "Standard Track - Artist.mp3" })
            assertTrue(listed.any { it.displayName == "Legacy Track - Old Artist.mp3" })

            val contentItem = WearDownloadedFile(
                name = entry.displayName,
                title = "Standard Track",
                artist = "Artist",
                filePath = "content://media/external/audio/media/99",
                sizeBytes = entry.sizeBytes,
                lastModifiedMs = entry.lastModifiedMs,
            ).toMediaItem()
            assertEquals("content://media/external/audio/media/99", contentItem.localConfiguration?.uri?.toString())

            assertTrue(storage.delete(entry.locator))
            assertFalse(storage.exists("Standard Track - Artist.mp3"))
        } finally {
            staged.delete()
            legacyOnly.delete()
            legacyDir.deleteRecursively()
        }
    }

    @Test
    @Config(sdk = [35])
    fun standardMusicStoragePublishesListsAndDeletesViaMediaStoreOnScopedStorage() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val backingDir = java.io.File(context.cacheDir, "fake_mediastore_audio").apply {
            deleteRecursively()
            mkdirs()
        }
        class Row(
            val id: Long,
            var displayName: String,
            var relativePath: String,
            var isPending: Int,
            val file: java.io.File,
        )
        val rows = LinkedHashMap<Long, Row>()
        var nextId = 100L
        val observedPendingStates = mutableListOf<Int>()
        val provider = object : ContentProvider() {
            override fun onCreate() = true
            override fun getType(uri: Uri): String? = "audio/mpeg"

            override fun insert(uri: Uri, values: ContentValues?): Uri {
                val id = nextId++
                val name = values?.getAsString(MediaStore.Audio.Media.DISPLAY_NAME).orEmpty()
                val rel = values?.getAsString(MediaStore.Audio.Media.RELATIVE_PATH).orEmpty()
                val pending = values?.getAsInteger(MediaStore.Audio.Media.IS_PENDING) ?: 0
                observedPendingStates += pending
                val file = java.io.File(backingDir, "$id.bin")
                rows[id] = Row(id, name, rel, pending, file)
                val itemUri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
                shadowOf(context.contentResolver).registerOutputStream(itemUri, java.io.FileOutputStream(file))
                return itemUri
            }

            override fun update(
                uri: Uri,
                values: ContentValues?,
                selection: String?,
                selectionArgs: Array<out String>?,
            ): Int {
                val id = runCatching { ContentUris.parseId(uri) }.getOrNull() ?: return 0
                val row = rows[id] ?: return 0
                values?.getAsInteger(MediaStore.Audio.Media.IS_PENDING)?.let {
                    row.isPending = it
                    observedPendingStates += it
                }
                return 1
            }

            override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int {
                val id = runCatching { ContentUris.parseId(uri) }.getOrNull() ?: return 0
                val removed = rows.remove(id) ?: return 0
                removed.file.delete()
                return 1
            }

            @Suppress("DEPRECATION")
            override fun query(
                uri: Uri,
                projection: Array<out String>?,
                selection: String?,
                selectionArgs: Array<out String>?,
                sortOrder: String?,
            ): MatrixCursor {
                val cols = projection ?: arrayOf(MediaStore.Audio.Media._ID)
                val cursor = MatrixCursor(cols)
                val itemId = runCatching { ContentUris.parseId(uri) }.getOrNull()
                val matched = rows.values.filter { row ->
                    if (itemId != null) return@filter row.id == itemId
                    val pendingOk = selection?.contains("is_pending", ignoreCase = true) != true || row.isPending == 0
                    val nameOk = selection?.contains("_display_name", ignoreCase = true) != true ||
                        row.displayName == selectionArgs?.firstOrNull()
                    pendingOk && nameOk
                }
                matched.forEach { row ->
                    val values = Array<Any?>(cols.size) { idx ->
                        when (cols[idx]) {
                            MediaStore.Audio.Media._ID -> row.id
                            MediaStore.Audio.Media.DISPLAY_NAME -> row.displayName
                            MediaStore.Audio.Media.RELATIVE_PATH -> row.relativePath
                            MediaStore.Audio.Media.SIZE -> row.file.length()
                            MediaStore.Audio.Media.DATE_MODIFIED -> (row.file.lastModified() / 1000L).coerceAtLeast(1L)
                            MediaStore.Audio.Media.DATA -> row.file.absolutePath
                            else -> null
                        }
                    }
                    cursor.addRow(values)
                }
                return cursor
            }
        }
        provider.attachInfo(context, ProviderInfo().apply { authority = MediaStore.AUTHORITY })
        ShadowContentResolver.registerProviderInternal(MediaStore.AUTHORITY, provider)

        val storage = StandardMusicStorage(context)
        val staged = java.io.File(storage.stagingDir("test_stage_q"), "sample.mp3")
        staged.writeBytes(ByteArray(256) { 0x5A })
        val legacyDir = java.io.File(context.filesDir, "legacy_test_downloads_q").apply { mkdirs() }
        val legacyOnly = java.io.File(legacyDir, "Legacy Track - Old Artist.mp3").apply {
            writeBytes(ByteArray(128) { 0x11 })
        }
        try {
            val entry = storage.publishAudioFile(
                stagedFile = staged,
                displayName = "Scoped Track - Artist.mp3",
                title = "Scoped Track",
                artist = "Artist",
            )
            assertTrue(entry.locator.startsWith("content://"))
            assertEquals(listOf(1, 0), observedPendingStates)
            assertEquals(StandardMusicStorage.PUBLIC_RELATIVE_PATH, rows.values.single().relativePath)
            assertEquals(256L, rows.values.single().file.length())
            assertTrue(storage.exists("Scoped Track - Artist.mp3"))

            val listed = storage.listStoredAudio(listOf(legacyDir))
            assertTrue(listed.any { it.displayName == "Scoped Track - Artist.mp3" && it.locator == entry.locator })
            assertTrue(listed.any { it.displayName == "Legacy Track - Old Artist.mp3" })

            assertTrue(storage.delete(entry.locator))
            assertFalse(storage.exists("Scoped Track - Artist.mp3"))
        } finally {
            staged.delete()
            legacyOnly.delete()
            legacyDir.deleteRecursively()
            backingDir.deleteRecursively()
        }
    }

    @Test
    fun formatStorageBytesFormatsHumanReadableUnits() {
        assertEquals("512 B", formatStorageBytes(512L))
        assertEquals("2 KB", formatStorageBytes(2048L))
        assertEquals("12.5 MB", formatStorageBytes((12.5 * 1024 * 1024).toLong()))
        assertEquals("1.50 GB", formatStorageBytes((1.5 * 1024 * 1024 * 1024).toLong()))
    }

    @Test
    fun buildDownloadConstraintsRespectsWifiAndChargingPolicy() {
        val strict = buildDownloadConstraints(WearDownloadPolicy(wifiOnly = true, chargingOnly = true))
        assertEquals(NetworkType.UNMETERED, strict.requiredNetworkType)
        assertTrue(strict.requiresCharging())

        val relaxed = buildDownloadConstraints(WearDownloadPolicy(wifiOnly = false, chargingOnly = false))
        assertEquals(NetworkType.CONNECTED, relaxed.requiredNetworkType)
        assertFalse(relaxed.requiresCharging())
    }

    @Test
    fun downloadControllerEnforcesNoCustomSourceAndSkipsLocalTracks(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val httpClient = HttpClient(OkHttp)
        try {
            val registry = SourceRegistry()
            val eventBus = EventBus()
            val aggregate = AggregateSearch(
                kwSource = KwSource(),
                kgSource = KgSource(),
                txSource = TxSource(),
                wySource = WySource(),
                mgSource = MgSource(),
                sourceRegistry = registry,
            )
            val userApiManager = UserApiManager(context, eventBus, registry, httpClient)
            userApiManager.apiList.value.forEach { userApiManager.removeApi(it.id) }
            val userApiController = WearUserApiController(userApiManager, registry, aggregate, httpClient)
            val lyricsController = WearLyricsController(context, LrcParser(), aggregate, registry, WearMultiSourceLyricEngine(httpClient))
            val downloadController = WearDownloadController(context, DownloadManager(), userApiController, lyricsController, httpClient)

            val localSong = MusicInfo(
                id = "local_1",
                name = "Local Song",
                singer = "Artist",
                source = KnownSources.LOCAL,
                meta = MusicInfoMetaLocal(songId = "local_1", albumName = "", filePath = "/tmp/local.mp3"),
            )
            assertEquals(WearEnqueueDownloadResult.LocalTrackSkipped, downloadController.enqueueSong(localSong))

            val onlineSong = MusicInfo(
                id = "wy_dl_1",
                name = "Blue Hour",
                singer = "LX Sessions",
                source = KnownSources.WY,
                meta = MusicInfoMetaOnline(songId = "wy_dl_1", albumName = ""),
            )
            assertEquals(WearEnqueueDownloadResult.NoCustomSource, downloadController.enqueueSong(onlineSong))
        } finally {
            httpClient.close()
        }
    }

    @Test
    fun playbackCacheManagerPersistsLimitAndClearsSafely(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val cacheManager = WearPlaybackCacheManager(context)
        cacheManager.setCacheLimitMb(500)
        assertEquals(500, cacheManager.cacheLimitMb())
        cacheManager.setCacheLimitMb(0)
        assertEquals(0, cacheManager.cacheLimitMb())
        cacheManager.setCacheLimitMb(WearPlaybackCacheManager.DEFAULT_LIMIT_MB)
        assertEquals(0L, cacheManager.clearCache())
        assertNotNull(cacheManager.buildDataSourceFactory())
    }

    @Test
    fun protoLayoutMaterial3TileBuildsForActiveAndEmptySnapshots() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val deviceParams = DeviceParametersBuilders.DeviceParameters.Builder()
            .setScreenWidthDp(227)
            .setScreenHeightDp(227)
            .setScreenDensity(2.0f)
            .setScreenShape(DeviceParametersBuilders.SCREEN_SHAPE_ROUND)
            .build()

        val activeRoot = buildLxWearTileLayout(
            context = context,
            deviceParameters = deviceParams,
            snapshot = LxWearTileSnapshot(
                tracks = listOf(
                    LxWearTileTrack("id_1", "Blue Hour", "LX Sessions"),
                    LxWearTileTrack("id_2", "Over the Horizon", "Samsung"),
                ),
                hasQueue = true,
            ),
        )
        assertNotNull(activeRoot)

        val emptyRoot = buildLxWearTileLayout(
            context = context,
            deviceParameters = deviceParams,
            snapshot = LxWearTileSnapshot(tracks = emptyList(), hasQueue = false),
        )
        assertNotNull(emptyRoot)
    }

    @Test
    fun ongoingActivityHelperUpdatesAndClearsWithoutError() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val helper = WearOngoingActivityHelper(context)
        helper.update("Blue Hour", isPlaying = true)
        helper.update("Blue Hour", isPlaying = false)
        helper.clear()
    }
}
