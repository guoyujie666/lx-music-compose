package cn.guoyujie666.music.compose.wear

import android.content.Context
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
        // The service creates its factory only once. New data sources must
        // honour the setting on this same factory after every change.
        val factory = cacheManager.buildDataSourceFactory()
        cacheManager.setCacheLimitMb(500)
        withTimeout(5_000) { cacheManager.cacheLimitFlow.first { it == 500 } }
        assertEquals("500", settings.getSettings().cacheSize)
        assertTrue(factory.createDataSource() is androidx.media3.datasource.cache.CacheDataSource)
        cacheManager.setCacheLimitMb(0)
        withTimeout(5_000) { cacheManager.cacheLimitFlow.first { it == 0 } }
        assertEquals("0", settings.getSettings().cacheSize)
        assertTrue(factory.createDataSource() !is androidx.media3.datasource.cache.CacheDataSource)
        cacheManager.setCacheLimitMb(WearPlaybackCacheManager.DEFAULT_LIMIT_MB)
        withTimeout(5_000) { cacheManager.cacheLimitFlow.first { it == WearPlaybackCacheManager.DEFAULT_LIMIT_MB } }
        assertEquals(0L, cacheManager.clearCache())
        assertTrue(factory.createDataSource() is androidx.media3.datasource.cache.CacheDataSource)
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
