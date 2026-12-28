package cn.guoyujie666.music.compose.wear

import android.content.Context
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import java.io.File
import cn.guoyujie666.music.compose.core.setting.SettingsManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.wear.protolayout.DeviceParametersBuilders
import androidx.work.NetworkType
import cn.guoyujie666.music.compose.core.event.EventBus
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
import cn.guoyujie666.music.compose.core.userapi.UserApiManager
import cn.guoyujie666.music.compose.wear.download.WearDownloadController
import cn.guoyujie666.music.compose.wear.download.WearDownloadPolicy
import cn.guoyujie666.music.compose.wear.download.WearEnqueueDownloadResult
import cn.guoyujie666.music.compose.wear.download.WearPlaybackCacheManager
import cn.guoyujie666.music.compose.wear.download.buildDownloadConstraints
import cn.guoyujie666.music.compose.wear.download.formatStorageBytes
import cn.guoyujie666.music.compose.wear.download.parseDownloadedFileName
import cn.guoyujie666.music.compose.wear.download.qualityExtension
import cn.guoyujie666.music.compose.wear.download.sanitizeDownloadFileName
import cn.guoyujie666.music.compose.wear.system.LxWearTileSnapshot
import cn.guoyujie666.music.compose.wear.system.WearOngoingActivityHelper
import cn.guoyujie666.music.compose.wear.system.buildLxWearTileLayout
import cn.guoyujie666.music.compose.wear.userapi.WearUserApiController
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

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
            val downloadController = WearDownloadController(context, DownloadManager(), userApiController, httpClient)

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
        val settings = SettingsManager(context)
        val cacheManager = WearPlaybackCacheManager(context, settings)
        val cacheDir = File(context.cacheDir, "wear_media_cache")

        // Creating the manager, shared factory and even a media source is not an
        // instruction to open the cache. The first media read initializes it.
        val factory = cacheManager.buildDataSourceFactory()
        val firstSource = factory.createDataSource()
        assertFalse(cacheDir.exists())
        cacheManager.setCacheLimitMb(500)
        withTimeout(5_000) { cacheManager.cacheLimitFlow.first { it == 500 } }
        assertEquals("500", settings.getSettings().cacheSize)
        assertFalse(cacheDir.exists())

        val file = File(context.cacheDir, "cached_data_test.bin").apply { writeBytes(ByteArray(128) { it.toByte() }) }
        val uri = Uri.fromFile(file)
        fun readFully(source: DataSource): Int {
            try {
                source.open(DataSpec(uri))
                val output = ByteArray(64)
                var count = 0
                while (true) {
                    val read = source.read(output, 0, output.size)
                    if (read == C.RESULT_END_OF_INPUT) return count
                    count += read
                }
            } finally {
                source.close()
            }
        }
        try {
            assertEquals(128, readFully(firstSource))
            assertTrue(cacheDir.exists())
            assertTrue(cacheManager.isFullyCached(uri.toString()))
            cacheManager.setCacheLimitMb(0)
            withTimeout(5_000) { cacheManager.cacheLimitFlow.first { it == 0 } }
            assertEquals("0", settings.getSettings().cacheSize)
            // The same source can be reopened and must choose the new policy.
            assertEquals(128, readFully(firstSource))
            assertFalse(cacheManager.isFullyCached(uri.toString()))
            assertEquals(0L, cacheManager.currentUsageBytes())

            cacheManager.setCacheLimitMb(WearPlaybackCacheManager.DEFAULT_LIMIT_MB)
            withTimeout(5_000) { cacheManager.cacheLimitFlow.first { it == WearPlaybackCacheManager.DEFAULT_LIMIT_MB } }
            assertEquals(128, readFully(factory.createDataSource()))
            assertTrue(cacheManager.isFullyCached(uri.toString()))
            assertEquals(0L, cacheManager.clearCache())
            assertFalse(cacheManager.isFullyCached(uri.toString()))
        } finally {
            file.delete()
        }
    }

    @Test
    fun startupCacheMigrationCannotOverwriteImmediateUserChange(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settings = SettingsManager(context)
        context.getSharedPreferences("wear_playback_cache_prefs", Context.MODE_PRIVATE).edit()
            .putInt("cache_limit_mb", 1024).putBoolean("cache_limit_migrated", false).commit()
        val cacheManager = WearPlaybackCacheManager(context, settings)
        cacheManager.setCacheLimitMb(100)
        withTimeout(5_000) { cacheManager.cacheLimitFlow.first { it == 100 } }
        assertEquals("100", settings.getSettings().cacheSize)
        assertTrue(context.getSharedPreferences("wear_playback_cache_prefs", Context.MODE_PRIVATE)
            .getBoolean("cache_limit_migrated", false))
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
            snapshot = LxWearTileSnapshot("Blue Hour", "LX Sessions", hasQueue = true),
        )
        assertNotNull(activeRoot)

        val emptyRoot = buildLxWearTileLayout(
            context = context,
            deviceParameters = deviceParams,
            snapshot = LxWearTileSnapshot(null, null, hasQueue = false),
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
