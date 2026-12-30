package cn.guoyujie666.music.compose.core.player

import android.content.Context
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import cn.guoyujie666.music.compose.core.event.EventBus
import cn.guoyujie666.music.compose.core.lyric.LrcParser
import cn.guoyujie666.music.compose.core.model.AppSetting
import cn.guoyujie666.music.compose.core.model.KnownSources
import cn.guoyujie666.music.compose.core.model.LyricInfo
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.MusicInfoMetaOnline
import cn.guoyujie666.music.compose.core.model.MusicToggleModes
import cn.guoyujie666.music.compose.core.model.PlaybackProgress
import cn.guoyujie666.music.compose.core.music.AggregateSearch
import cn.guoyujie666.music.compose.core.music.MusicSource
import cn.guoyujie666.music.compose.core.music.SearchResult
import cn.guoyujie666.music.compose.core.music.SourceRegistry
import cn.guoyujie666.music.compose.core.setting.SettingsManager
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Exercises the real controller without a device, real DataStore, network, or Media3 player. */
@OptIn(ExperimentalCoroutinesApi::class)
class PlayerControllerTest {
    private val dispatcher = StandardTestDispatcher()
    private val savedState = mutableMapOf<String, Any?>()
    private val cachedState = mutableMapOf<String, Any?>()
    private val qualities = mutableMapOf<String, Any?>()
    private var streamReady: ((Long) -> Unit)? = null
    private val loads = mutableListOf<Load>()
    private val urlGates = mutableListOf<CompletableDeferred<Result<String>>>()
    private lateinit var context: Context
    private lateinit var settings: SettingsManager
    private lateinit var settingsState: MutableStateFlow<AppSetting>
    private val sleepTimerPreferenceWrites = mutableListOf<SleepTimerPreferences>()
    private lateinit var lrcParser: LrcParser
    private var queueSnapshotWrites = 0
    private lateinit var manager: ExoPlayerManager
    private lateinit var source: MusicSource
    private lateinit var registry: SourceRegistry
    private lateinit var aggregate: AggregateSearch
    private lateinit var controller: PlayerController
    private var loadedRequestId: Long? = null
    private var seekAdjusted: ((Long, Long) -> Unit)? = null
    private var position = 0L
    private var detectedDuration = 0L
    private var elapsedRealtimeOffset = 0L
    private var completion: ((Long) -> Unit)? = null
    private var playbackPaused: ((Long) -> Unit)? = null
    private var playerError: ((Long, String) -> Unit)? = null
    private var qualityFailure: ((Long, String) -> Boolean)? = null
    private var durationReady: ((Long, Long) -> Unit)? = null

    private val a = song("A", interval = "03:00")
    private val b = song("B", interval = "02:00")
    private val c = song("C", interval = "01:00")

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        mockkStatic(SystemClock::class)
        every { SystemClock.elapsedRealtime() } answers { dispatcher.scheduler.currentTime + elapsedRealtimeOffset }
        // Controller also switches to IO for metadata. Keep every branch on one virtual clock.
        mockkStatic(Dispatchers::class)
        every { Dispatchers.IO } returns dispatcher

        mockkStatic(Log::class)
        every { Log.d(any(), any()) } returns 0
        every { Log.i(any(), any()) } returns 0
        every { Log.w(any(), any<String>()) } returns 0
        every { Log.e(any(), any()) } returns 0
        every { Log.e(any(), any(), any()) } returns 0

        mockkStatic(Looper::class)
        every { Looper.getMainLooper() } returns mockk(relaxed = true)
        mockkConstructor(Handler::class)
        // Do not run Toast's Android-only Runnable in local JVM tests.
        every { anyConstructed<Handler>().post(any()) } returns true

        context = mockk(relaxed = true)
        val playPreferences = preferences(savedState)
        val cachePreferences = preferences(cachedState)
        val qualityPreferences = preferences(qualities)
        every { context.getSharedPreferences("lx_song_qualities", Context.MODE_PRIVATE) } returns qualityPreferences
        every { context.getSharedPreferences("lx_play_state", Context.MODE_PRIVATE) } returns playPreferences
        every { context.getSharedPreferences("lx_cache", Context.MODE_PRIVATE) } returns cachePreferences

        // Mocking the settings boundary means its Context DataStore delegate is never initialized.
        settings = mockk(relaxed = true)
        lrcParser = mockk(relaxed = true)
        manager = mockk(relaxed = true)
        source = mockk(relaxed = true)
        registry = mockk(relaxed = true)
        aggregate = mockk(relaxed = true)
        every { source.sourceId } returns KnownSources.KW
        every { source.isEnabled } returns true
        every { registry.getSource(any()) } returns source
        every { registry.getAllSources() } returns listOf(source)
        every { aggregate.getSource(any()) } returns source
        every { aggregate.allSources } returns emptyList()
        coEvery { source.getMusicUrl(any(), any()) } answers {
            val music = firstArg<MusicInfo>()
            Result.success("https://audio.test/${music.source}/${music.id}")
        }
        coEvery { source.getPic(any()) } returns Result.success("")
        coEvery { source.getLyric(any()) } returns Result.success(LyricInfo())

        every { manager.currentRequestId } answers { loadedRequestId }
        every { manager.preparingPlayback } returns MutableStateFlow(false)
        every { manager.bufferingPlayback } returns MutableStateFlow(false)
        every { manager.onStreamReady = any() } answers { streamReady = firstArg() }
        every { manager.currentPosition } answers { position }
        every { manager.duration } answers { detectedDuration }
        every { manager.onCompletion = any() } answers { completion = firstArg() }
        every { manager.onSeekAdjusted = any() } answers { seekAdjusted = firstArg() }
        every { manager.onPlaybackPaused = any() } answers { playbackPaused = firstArg() }
        every { manager.onPlayerError = any() } answers { playerError = firstArg() }
        every { manager.onStreamQualityFailure = any() } answers { qualityFailure = firstArg() }
        every { manager.onDurationReady = any() } answers { durationReady = firstArg() }
        every { manager.resetPlayback(any()) } answers {
            loadedRequestId = null
            position = 0L
            detectedDuration = 0L
        }
        every { manager.seekTo(any()) } answers { position = firstArg() }
        coEvery { manager.validateAudioCache(any()) } returns true
        every { manager.playUrl(any(), any(), any(), any(), any(), any(), any(), any(), any()) } answers {
            val load = Load(
                url = arg(0),
                title = arg(1),
                durationMs = arg(4),
                requestId = arg(5),
                startPositionMs = arg(6),
                autoPlay = arg(7)
            )
            loads += load
            loadedRequestId = load.requestId
            position = load.startPositionMs
            detectedDuration = load.durationMs
        }
    }

    @After
    fun tearDown() {
        // Each test destroys inside runTest so its progress ticker cannot keep runTest alive.
        Dispatchers.resetMain()
        unmockkAll()
    }

    @Test
    fun qualitySwitchKeepsPausedPositionAndIsRememberedOnlyForThisSong() = regression {
        coEvery { source.getMusicUrl(any(), any()) } answers {
            Result.success("https://audio.test/${firstArg<MusicInfo>().id}/${secondArg<String>()}")
        }
        coEvery { manager.validateAudioCache(any(), any()) } returns true
        createController(AppSetting(playQuality = "128k"))
        controller.playInList("main", listOf(a, b), 0)
        runCurrent()
        controller.pause()
        position = 73_500
        val request = loads.single().requestId
        coEvery { manager.inspectCachedAudio(any()) } returns AudioStreamInfo(bytes = 1234567)
        val probe = controller.probeQuality(a, "flac")
        assertEquals(1234567L, probe?.info?.bytes)
        val url = probe?.url
        assertEquals("https://audio.test/A/flac", url)
        assertTrue(controller.selectQuality(a, "flac", url))
        assertEquals(request, loads.last().requestId)
        assertEquals(73_500L, loads.last().startPositionMs)
        assertFalse(loads.last().autoPlay)
        assertNull(qualities[a.id])
        streamReady!!.invoke(request)
        assertEquals("flac", qualities[a.id])
        assertEquals("flac", controller.currentQuality.value)
        controller.playNext(isAuto = false)
        runCurrent()
        assertCurrent(b)
        assertEquals("128k", controller.currentQuality.value)
        assertFalse(controller.selectQuality(a, "flac", url))
        controller.playPrev(isAuto = false)
        runCurrent()
        assertCurrent(a)
        assertEquals(url, loads.last().url)
        assertEquals("flac", controller.currentQuality.value)
    }

    @Test
    fun networkQualityIsSampledPerTrackAndNeverInterruptsAnActiveTrack() = regression {
        val network = mockk<Network>()
        val connectivity = mockk<ConnectivityManager>()
        val caps = mockk<NetworkCapabilities>()
        var transport = NetworkCapabilities.TRANSPORT_WIFI
        every { context.getSystemService(Context.CONNECTIVITY_SERVICE) } returns connectivity
        every { connectivity.activeNetwork } returns network
        every { connectivity.getNetworkCapabilities(network) } returns caps
        every { caps.hasTransport(any()) } answers { firstArg<Int>() == transport }
        coEvery { source.getMusicUrl(any(), any()) } answers {
            Result.success("https://audio.test/${firstArg<MusicInfo>().id}/${secondArg<String>()}")
        }
        createController(AppSetting(
            playQuality = "320k", networkPlayQualityEnabled = true,
            wifiPlayQuality = "flac24bit", mobilePlayQuality = "128k",
        ))
        controller.playInList("main", listOf(a, b, c), 0)
        runCurrent()
        assertEquals("flac24bit", controller.currentQuality.value)
        transport = NetworkCapabilities.TRANSPORT_CELLULAR
        runCurrent()
        assertEquals(1, loads.size)
        controller.playNext(isAuto = false)
        runCurrent()
        assertEquals("128k", controller.currentQuality.value)
        assertEquals("https://audio.test/B/128k", loads.last().url)
        transport = NetworkCapabilities.TRANSPORT_ETHERNET
        controller.playNext(isAuto = false)
        runCurrent()
        assertEquals("320k", controller.currentQuality.value)
        assertEquals("https://audio.test/C/320k", loads.last().url)
        every { connectivity.activeNetwork } returns null
        controller.playPrev(isAuto = false)
        runCurrent()
        assertEquals("320k", controller.currentQuality.value)
    }

    @Test
    fun disabledNetworkModeAndRememberedSongChoiceKeepTheirPrecedence() = regression {
        val connectivity = mockk<ConnectivityManager>()
        val network = mockk<Network>()
        val caps = mockk<NetworkCapabilities>()
        every { context.getSystemService(Context.CONNECTIVITY_SERVICE) } returns connectivity
        every { connectivity.activeNetwork } returns network
        every { connectivity.getNetworkCapabilities(network) } returns caps
        every { caps.hasTransport(any()) } answers {
            firstArg<Int>() == NetworkCapabilities.TRANSPORT_CELLULAR
        }
        qualities[a.id] = "flac"
        createController(AppSetting(
            playQuality = "320k", networkPlayQualityEnabled = true,
            wifiPlayQuality = "flac24bit", mobilePlayQuality = "128k",
        ))
        controller.playInList("main", listOf(a, b, c), 0)
        runCurrent()
        assertEquals("flac", controller.currentQuality.value)
        controller.playNext(isAuto = false)
        runCurrent()
        assertEquals("128k", controller.currentQuality.value)
        settingsState.value = settingsState.value.copy(networkPlayQualityEnabled = false)
        controller.playNext(isAuto = false)
        runCurrent()
        assertEquals("320k", controller.currentQuality.value)
        assertEquals("flac", qualities[a.id])
    }

    @Test
    fun networkTierCapsAlternateSourceAndInitialRecoveryAfterNetworkChange() = regression {
        val connectivity = mockk<ConnectivityManager>()
        val network = mockk<Network>()
        val caps = mockk<NetworkCapabilities>()
        var transport = NetworkCapabilities.TRANSPORT_WIFI
        every { context.getSystemService(Context.CONNECTIVITY_SERVICE) } returns connectivity
        every { connectivity.activeNetwork } returns network
        every { connectivity.getNetworkCapabilities(network) } returns caps
        every { caps.hasTransport(any()) } answers { firstArg<Int>() == transport }
        val alternate = mockk<MusicSource>(relaxed = true)
        val candidate = a.copy(id = "alternateA", source = KnownSources.WY)
        every { alternate.sourceId } returns KnownSources.WY
        every { alternate.isEnabled } returns true
        every { registry.getSource(KnownSources.WY) } returns alternate
        every { aggregate.allSources } returns listOf(alternate)
        coEvery { alternate.searchMusic(any(), any(), any()) } returns Result.success(SearchResult(listOf(candidate)))
        coEvery { alternate.getLyric(any()) } returns Result.success(LyricInfo())
        coEvery { alternate.getPic(any()) } returns Result.success("")
        val primaryTiers = mutableListOf<String>()
        val alternateTiers = mutableListOf<String>()
        coEvery { source.getMusicUrl(a, any()) } answers {
            primaryTiers += secondArg<String>()
            Result.failure(IllegalStateException("unavailable"))
        }
        coEvery { alternate.getMusicUrl(candidate, any()) } answers {
            val tier = secondArg<String>()
            alternateTiers += tier
            Result.success("https://audio.test/alternate/$tier")
        }
        coEvery { manager.validateAudioCache(any(), any()) } returns false
        createController(AppSetting(
            playQuality = "flac24bit", networkPlayQualityEnabled = true,
            wifiPlayQuality = "flac", mobilePlayQuality = "192k",
        ))
        controller.playInList("main", listOf(a), 0)
        runCurrent()
        assertEquals(listOf("flac", "320k", "192k", "128k"), primaryTiers)
        assertEquals(listOf("flac"), alternateTiers)
        assertEquals("flac", controller.currentQuality.value)
        transport = NetworkCapabilities.TRANSPORT_CELLULAR
        assertTrue(qualityFailure!!.invoke(loads.single().requestId, "HTTP 403"))
        runCurrent()
        assertEquals(listOf("flac", "192k"), alternateTiers)
        assertEquals("192k", controller.currentQuality.value)
        assertEquals("https://audio.test/alternate/192k", loads.last().url)
    }

    @Test
    fun fastFallbackUsesConcurrentSearchAndSameTierWinnerWithoutStalePlayback() = regression {
        val alternateFirst = mockk<MusicSource>(relaxed = true)
        val alternateSecond = mockk<MusicSource>(relaxed = true)
        val stalledSearch = mockk<MusicSource>(relaxed = true)
        val first = a.copy(id = "alternate1", source = KnownSources.WY)
        val second = a.copy(id = "alternate2", source = KnownSources.TX)
        every { alternateFirst.sourceId } returns first.source
        every { alternateSecond.sourceId } returns second.source
        every { stalledSearch.sourceId } returns KnownSources.KG
        listOf(alternateFirst, alternateSecond, stalledSearch).forEach {
            every { it.isEnabled } returns true
            coEvery { it.getLyric(any()) } returns Result.success(LyricInfo())
            coEvery { it.getPic(any()) } returns Result.success("")
        }
        every { registry.getSource(first.source) } returns alternateFirst
        every { registry.getSource(second.source) } returns alternateSecond
        every { aggregate.allSources } returns listOf(alternateFirst, alternateSecond, stalledSearch)
        coEvery { alternateFirst.searchMusic(any(), any(), any()) } returns Result.success(SearchResult(listOf(first)))
        coEvery { alternateSecond.searchMusic(any(), any(), any()) } returns Result.success(SearchResult(listOf(second)))
        var searchCancelled = false
        coEvery { stalledSearch.searchMusic(any(), any(), any()) } coAnswers {
            try { awaitCancellation() } finally { searchCancelled = true }
        }
        coEvery { source.getMusicUrl(a, any()) } coAnswers { awaitCancellation() }
        var firstCancelled = false
        coEvery { alternateFirst.getMusicUrl(first, any()) } coAnswers {
            try { awaitCancellation() } finally { firstCancelled = true }
        }
        val tried = mutableListOf<String>()
        coEvery { alternateSecond.getMusicUrl(second, any()) } coAnswers {
            tried += secondArg<String>()
            delay(100)
            Result.success("https://audio.test/winner")
        }
        createController(AppSetting(playQuality = "flac", fastToggleSource = true))
        controller.playInList("main", listOf(a, b), 0)
        advanceTimeBy(8_350)
        runCurrent()
        assertTrue(searchCancelled)
        assertTrue(firstCancelled)
        assertEquals(listOf("flac"), tried)
        assertEquals("flac", controller.currentQuality.value)
        assertEquals("https://audio.test/winner", loads.single().url)
        assertEquals("A", loads.single().title)
        assertFalse(cachedState.keys.any { "alternate1" in it })
        controller.playNext(isAuto = false)
        runCurrent()
        assertEquals(listOf("A", "B"), loads.map { it.title })
    }

    @Test
    fun localFilesIgnoreNetworkSpecificQuality() = regression {
        val local = MusicInfo.local("local", "Local", "Artist", filePath = "/tmp/local.flac", ext = "flac")
        val tried = mutableListOf<String>()
        coEvery { source.getMusicUrl(local, any()) } answers {
            tried += secondArg<String>()
            Result.success("file:///tmp/local.flac")
        }
        createController(AppSetting(
            playQuality = "320k", networkPlayQualityEnabled = true,
            wifiPlayQuality = "flac24bit", mobilePlayQuality = "128k",
        ))
        controller.playInList("main", listOf(local), 0)
        runCurrent()
        assertEquals(listOf("320k"), tried)
        assertEquals("file:///tmp/local.flac", loads.single().url)
        assertNull(controller.currentQuality.value)
    }

    @Test
    fun failedQualityChangeRestoresTheOriginalStreamWithoutSkipping() = regression {
        createController(AppSetting(playQuality = "128k"))
        controller.playInList("main", listOf(a, b), 0)
        runCurrent()
        val initial = loads.single()
        position = 19_000
        assertTrue(controller.selectQuality(a, "flac", "https://audio.test/broken"))
        playerError!!.invoke(initial.requestId, "failed")
        runCurrent()
        assertEquals(initial.url, loads.last().url)
        assertEquals(19_000L, loads.last().startPositionMs)
        assertTrue(loads.last().autoPlay)
        assertEquals("128k", controller.currentQuality.value)
        assertNull(qualities[a.id])
        assertCurrent(a)
    }

    @Test
    fun missingPreferredQualityFallsBackWithoutLosingThePreference() = regression {
        qualities[a.id] = "flac"
        coEvery { source.getMusicUrl(a, "flac") } returns Result.failure(IllegalStateException("offline"))
        createController(AppSetting(playQuality = "320k"))
        controller.playInList("main", listOf(a), 0)
        runCurrent()
        assertEquals("320k", controller.currentQuality.value)
        assertEquals("flac", qualities[a.id])
        assertNull(cachedState["@url__${a.id}_flac"])
        assertEquals(loads.single().url, cachedState["@url__${a.id}_320k"])
    }

    @Test
    fun configuredQualityFallsThroughInDescendingOrderWithoutPollutingHigherTierCache() = regression {
        val tried = mutableListOf<String>()
        coEvery { source.getMusicUrl(a, any()) } answers {
            val tier = secondArg<String>()
            tried += tier
            if (tier == "192k") Result.success("https://audio.test/A/192k")
            else Result.failure(IllegalStateException("unavailable"))
        }
        createController(AppSetting(playQuality = "flac24bit"))
        controller.playInList("main", listOf(a), 0)
        runCurrent()
        assertEquals(listOf("flac24bit", "flac", "320k", "192k"), tried)
        assertEquals("192k", controller.currentQuality.value)
        assertEquals("https://audio.test/A/192k", cachedState["@url__${a.id}_192k"])
        assertNull(cachedState["@url__${a.id}_flac24bit"])
        assertNull(cachedState["@url__${a.id}_flac"])
        assertNull(cachedState["@url__${a.id}_320k"])
        assertNull(qualities[a.id])
    }

    @Test
    fun lowerTierCachedUrlDoesNotOverrideConfiguredQuality() = regression {
        cachedState["@url__${a.id}_128k"] = "https://audio.test/old-low"
        coEvery { source.getMusicUrl(a, "320k") } returns Result.success("https://audio.test/new-high")
        createController(AppSetting(playQuality = "320k"))
        controller.playInList("main", listOf(a), 0)
        runCurrent()
        assertEquals("https://audio.test/new-high", loads.single().url)
        assertEquals("320k", controller.currentQuality.value)
    }

    @Test
    fun initiallyUnplayableUrlFallsBackInTheSameTrackUntilReady() = regression {
        coEvery { source.getMusicUrl(a, any()) } answers {
            Result.success("https://audio.test/A/${secondArg<String>()}")
        }
        coEvery { manager.validateAudioCache(any(), any()) } returns false
        createController(AppSetting(playQuality = "flac"))
        controller.playInList("main", listOf(a, b), 0)
        runCurrent()
        val request = loads.single().requestId
        controller.seekTo(3_500L)
        assertTrue(qualityFailure!!.invoke(request, "HTTP 403"))
        runCurrent()
        assertEquals("320k", controller.currentQuality.value)
        assertEquals(request, loads.last().requestId)
        assertEquals(3_500L, loads.last().startPositionMs)
        assertNull(cachedState["@url__${a.id}_flac"])
        assertTrue(qualityFailure!!.invoke(request, "unsupported decoder"))
        runCurrent()
        assertEquals("192k", controller.currentQuality.value)
        assertEquals(listOf("https://audio.test/A/flac", "https://audio.test/A/320k", "https://audio.test/A/192k"), loads.map { it.url })
        assertNull(qualities[a.id])
        assertCurrent(a)
        streamReady!!.invoke(request)
        assertFalse(qualityFailure!!.invoke(request, "HTTP 404"))
    }

    @Test
    fun completeCacheAndUserPauseDoNotTriggerAutomaticLowerQualityPlayback() = regression {
        coEvery { manager.validateAudioCache(any(), any()) } returns true
        createController(AppSetting(playQuality = "flac"))
        controller.playInList("main", listOf(a), 0)
        runCurrent()
        val request = loads.single().requestId
        assertTrue(qualityFailure!!.invoke(request, "unsupported decoder"))
        runCurrent()
        assertEquals(1, loads.size)
        assertEquals("flac", controller.currentQuality.value)
        controller.pause()
        assertFalse(qualityFailure!!.invoke(request, "HTTP 404"))
    }

    @Test
    fun completeAudioCacheReusesItsUrlWithoutResolvingAgain() = regression {
        val prefsKey = "@url__${a.id}_${AppSetting().playQuality}"
        val oldUrl = "https://audio.test/cached"
        cachedState[prefsKey] = oldUrl
        val checked = mutableListOf<String>()
        coEvery { manager.validateAudioCache(any()) } coAnswers {
            checked += firstArg<String>()
            true
        }
        coEvery { source.getMusicUrl(any(), any()) } coAnswers { error("Should use the complete cache") }
        createController()

        controller.playInList("main", listOf(a), 0)
        runCurrent()

        assertEquals(oldUrl, loads.single().url)
        assertEquals(listOf(oldUrl), checked)
    }

    @Test
    fun incompleteAudioCacheWaitsForARefreshedUrlAndKeepsPendingSeek() = regression {
        val prefsKey = "@url__${a.id}_${AppSetting().playQuality}"
        val oldUrl = "https://audio.test/expired"
        val newUrl = "https://audio.test/refreshed"
        cachedState[prefsKey] = oldUrl
        val checked = mutableListOf<String>()
        coEvery { manager.validateAudioCache(any()) } coAnswers {
            val url = firstArg<String>()
            checked += url
            url != oldUrl
        }
        val gate = urlGate()
        coEvery { source.getMusicUrl(a, any()) } coAnswers { gate.await() }
        createController()

        controller.playInList("main", listOf(a), 0)
        runCurrent()
        assertTrue(loads.isEmpty())
        assertNull(cachedState[prefsKey])
        controller.seekTo(65_000)
        gate.complete(Result.success(newUrl))
        runCurrent()

        assertEquals(newUrl, loads.single().url)
        assertEquals(65_000L, loads.single().startPositionMs)
        assertEquals(newUrl, cachedState[prefsKey])
        assertEquals(listOf(oldUrl, newUrl), checked)
    }

    @Test
    fun explicitSelectionAndRepeatedTapsNavigateFromSelectedQueuePosition() = regression {
        createController()
        val queue = listOf(a, b)
        controller.playInList("main", queue, 0)
        runCurrent()
        controller.playInList("main", queue, 1)
        runCurrent()
        controller.playNext(isAuto = false)
        runCurrent()
        assertCurrent(a)
        assertEquals(listOf("A", "B", "A"), loads.map { it.title })

        repeat(3) {
            controller.playInList("main", queue, 1)
            runCurrent()
        }
        controller.playNext(isAuto = false)
        runCurrent()
        assertCurrent(a)
        assertEquals("A", loads.last().title)
        assertEquals(0, controller.playInfo.value.playerPlayIndex)
    }

    @Test
    fun singleRepeatKeepsAutomaticNextButManualNextAdvances() = regression {
        createController(AppSetting(togglePlayMethod = MusicToggleModes.SINGLE_LOOP))
        controller.playInList("main", listOf(a, b), 0)
        runCurrent()
        controller.playNext(isAuto = false)
        runCurrent()
        assertCurrent(b)

        controller.playNext(isAuto = true)
        runCurrent()
        assertCurrent(b)
        assertEquals(listOf("A", "B", "B"), loads.map { it.title })
        assertEquals(0L, loads.last().startPositionMs)
    }

    @Test
    fun naturalCompletionKeepsSessionItemWhileNextUrlLoadsAndRespectsPendingControls() = regression {
        createController()
        controller.playInList("main", listOf(a, b), 0)
        runCurrent()
        val oldRequest = loads.single().requestId
        val gate = urlGate()
        coEvery { source.getMusicUrl(b, any()) } coAnswers { gate.await() }

        completion!!.invoke(oldRequest)
        runCurrent()
        assertCurrent(b)
        assertNull(loadedRequestId)
        assertEquals(listOf("A"), loads.map { it.title })
        verify(exactly = 2) { manager.resetPlayback(clearMediaItems = false) }
        verify(exactly = 0) { manager.resetPlayback(clearMediaItems = true) }

        // Retaining A for the session must not let pending controls play or seek A.
        controller.seekTo(18_000L)
        controller.pause()
        controller.play()
        completion!!.invoke(oldRequest)
        durationReady!!.invoke(oldRequest, 999_000L)
        runCurrent()
        assertCurrent(b)
        assertEquals(120_000L, controller.progress.value.maxPlayTime)
        verify(exactly = 0) { manager.play() }
        verify(exactly = 0) { manager.seekTo(any()) }
        controller.pause()

        gate.complete(Result.success("https://audio.test/B"))
        runCurrent()
        assertEquals(listOf("A", "B"), loads.map { it.title })
        assertEquals(18_000L, loads.last().startPositionMs)
        assertFalse(loads.last().autoPlay)
        assertFalse(controller.isPlaying.value)
        verify(exactly = 0) { manager.resetPlayback(clearMediaItems = true) }

        controller.stop()
        assertNull(controller.currentMusicInfo.value)
        verify(exactly = 1) { manager.resetPlayback(clearMediaItems = true) }
    }

    @Test
    fun naturalSingleRepeatKeepsSessionItemAndRestartsFromBeginning() = regression {
        createController(AppSetting(togglePlayMethod = MusicToggleModes.SINGLE_LOOP))
        controller.playInList("main", listOf(a, b), 0)
        runCurrent()
        val request = loads.single().requestId
        position = 180_000L

        completion!!.invoke(request)
        runCurrent()
        assertCurrent(a)
        assertEquals(listOf("A", "A"), loads.map { it.title })
        assertNotEquals(request, loads.last().requestId)
        assertEquals(0L, loads.last().startPositionMs)
        assertTrue(loads.last().autoPlay)
        verify(exactly = 2) { manager.resetPlayback(clearMediaItems = false) }
        verify(exactly = 0) { manager.resetPlayback(clearMediaItems = true) }
    }

    @Test
    fun naturalCompletionAtEndOfNonLoopingQueueStillClearsSessionItem() = regression {
        createController(AppSetting(togglePlayMethod = MusicToggleModes.LIST))
        controller.playInList("main", listOf(a, b), 1)
        runCurrent()

        completion!!.invoke(loads.single().requestId)
        runCurrent()
        assertNull(controller.currentMusicInfo.value)
        assertFalse(controller.isPlaying.value)
        assertEquals(listOf("B"), loads.map { it.title })
        verify(exactly = 1) { manager.resetPlayback(clearMediaItems = false) }
        verify(exactly = 1) { manager.resetPlayback(clearMediaItems = true) }
    }

    @Test
    fun lyricClockReadsRealPositionWithoutIncreasingProgressEmissions() = regression {
        createController()
        controller.playInList("main", listOf(a, b), 0)
        runCurrent()

        position = 250L
        assertEquals(250L, controller.lyricPlaybackPosition())
        assertEquals(0L, controller.progress.value.nowPlayTime)
        position = 750L
        assertEquals(750L, controller.lyricPlaybackPosition())
        assertEquals(0L, controller.progress.value.nowPlayTime)

        val gate = urlGate()
        coEvery { source.getMusicUrl(b, any()) } coAnswers { gate.await() }
        controller.playInList("main", listOf(a, b), 1)
        runCurrent()
        position = 9_000L
        assertEquals(0L, controller.lyricPlaybackPosition())
        controller.seekTo(42_000L)
        assertEquals(42_000L, controller.lyricPlaybackPosition())
    }

    @Test
    fun lyricClockUsesAppliedSpeedAndFreezesDuringRealBuffering() = regression {
        createController(AppSetting(playbackRate = 1.5f))
        controller.playInList("main", listOf(a, b), 0)
        runCurrent()
        every { manager.actualPlaybackSpeed } returns 1f
        every { manager.isPlaying } returns true
        assertEquals(1f, controller.lyricPlaybackSpeed(), 0f)
        every { manager.actualPlaybackSpeed } returns 1.25f
        assertEquals(1.25f, controller.lyricPlaybackSpeed(), 0f)
        every { manager.isPlaying } returns false
        assertTrue(controller.isPlaying.value) // Play intent stays on while buffering.
        assertEquals(0f, controller.lyricPlaybackSpeed(), 0f)
    }

    @Test
    fun pausedSeekAndDecoderAdjustmentResetLyricsEvenBetweenProgressTicks() = regression {
        createController()
        controller.playInList("main", listOf(a, b), 0)
        runCurrent()
        controller.pause()
        controller.seekTo(42_000L)
        val first = controller.progress.value
        controller.seekTo(42_000L)
        assertEquals(first.seekRevision + 1L, controller.progress.value.seekRevision)
        position = 41_920L
        seekAdjusted!!.invoke(loads.single().requestId, position)
        assertEquals(position, controller.progress.value.nowPlayTime)
        assertEquals(position, controller.lyricPlaybackPosition())
        controller.seekTo(500L)
        seekAdjusted!!.invoke(loads.single().requestId - 1, 5_000L)
        assertEquals(500L, controller.progress.value.nowPlayTime)
        assertEquals(500L, controller.lyricPlaybackPosition())
    }

    @Test
    fun progressUpdatesOncePerSecondWhileExplicitSeekUpdatesImmediately() = regression {
        createController()
        controller.playInList("main", listOf(a, b), 0)
        runCurrent()
        assertEquals(0L, controller.progress.value.nowPlayTime)

        position = 999L
        advanceTimeBy(999L)
        runCurrent()
        assertEquals(0L, controller.progress.value.nowPlayTime)

        position = 1_000L
        advanceTimeBy(1L)
        runCurrent()
        assertEquals(1_000L, controller.progress.value.nowPlayTime)

        position = 1_999L
        advanceTimeBy(999L)
        runCurrent()
        assertEquals(1_000L, controller.progress.value.nowPlayTime)

        position = 2_000L
        advanceTimeBy(1L)
        runCurrent()
        assertEquals(2_000L, controller.progress.value.nowPlayTime)

        controller.seekTo(42_000L)
        assertEquals(42_000L, controller.progress.value.nowPlayTime)
        controller.playNext(isAuto = false)
        assertEquals(0L, controller.progress.value.nowPlayTime)
        runCurrent()
        assertCurrent(b)
        assertEquals(0L, controller.progress.value.nowPlayTime)
    }

    @Test
    fun deletingCurrentAndEarlierSongsStartsNextAtZeroEvenDuringUrlLookup() = regression {
        createController()
        controller.playInList("main", listOf(a, b, c), 1)
        runCurrent()
        controller.seekTo(74_000L)
        val gate = urlGate()
        coEvery { source.getMusicUrl(c, any()) } coAnswers { gate.await() }
        controller.onListSongsRemoved("main", setOf(a.id, b.id))
        runCurrent()
        assertCurrent(c)
        assertEquals(0L, controller.progress.value.nowPlayTime)
        assertEquals(0f, controller.progress.value.progress, 0f)
        assertEquals(0L, savedState["time"])
        assertEquals(0L, controller.lyricPlaybackPosition())
        gate.complete(Result.success("https://example.com/c"))
        runCurrent()
        assertEquals(0L, loads.last().startPositionMs)
        controller.playPrev()
        runCurrent()
        assertCurrent(c)
        controller.onListSongsRemoved("main", setOf(c.id))
        assertNull(controller.currentMusicInfo.value)
    }

    @Test
    fun removingAnotherSongPreservesTimeAndRemovingLastTrialSongWrapsToFirst() = regression {
        createController()
        controller.addToDefaultList(listOf(a, b, c))
        controller.playInList("default", controller.getDefaultList(), 2)
        runCurrent()
        controller.seekTo(31_000L)
        controller.removeFromDefaultList(setOf(b.id))
        assertEquals(31_000L, controller.progress.value.nowPlayTime)
        controller.removeFromDefaultList(setOf(c.id))
        assertCurrent(a)
        assertEquals(0L, controller.progress.value.nowPlayTime)
        runCurrent()
        assertEquals(0L, loads.last().startPositionMs)
        assertEquals(listOf(a), controller.getDefaultList())
    }

    @Test
    fun seekOfLoadedSongDoesNotBecomeNextSongsStartPosition() = regression {
        createController()
        controller.playInList("main", listOf(a, b), 0)
        runCurrent()
        controller.seekTo(42_000L)
        verify(exactly = 1) { manager.seekTo(42_000L) }
        assertEquals(42_000L, controller.progress.value.nowPlayTime)

        controller.playNext(isAuto = false)
        runCurrent()
        assertCurrent(b)
        assertEquals(0L, loads.last().startPositionMs)
        assertEquals(0L, controller.progress.value.nowPlayTime)
        verify(exactly = 1) { manager.seekTo(any()) }
    }

    @Test
    fun seekWhileNewSongLoadsNeverSeeksPreviousMediaOrLeaksIntoAnotherSong() = regression {
        createController()
        val gate = urlGate()
        coEvery { source.getMusicUrl(b, any()) } coAnswers { gate.await() }
        val queue = listOf(a, b, c)
        controller.playInList("main", queue, 0)
        runCurrent()
        controller.playInList("main", queue, 1)
        runCurrent()
        controller.seekTo(18_000L)
        verify(exactly = 0) { manager.seekTo(any()) }

        controller.playInList("main", queue, 2)
        runCurrent()
        gate.complete(Result.success("https://audio.test/late-B"))
        runCurrent()
        assertCurrent(c)
        assertEquals(listOf("A", "C"), loads.map { it.title })
        assertEquals(0L, loads.last().startPositionMs)
    }

    @Test
    fun savePlayTimeSettingChangesTakeEffectDuringCurrentSession() = regression {
        createController(AppSetting(isSavePlayTime = false))
        controller.playInList("main", listOf(a, b), 0)
        runCurrent()
        assertEquals(0L, savedState["time"])

        // Enabling takes an immediate real-position snapshot, between progress ticks.
        position = 11_250L
        settingsState.value = settingsState.value.copy(isSavePlayTime = true)
        runCurrent()
        assertEquals(11_250L, savedState["time"])
        position = 13_250L
        advanceTimeBy(2_000L)
        runCurrent()
        assertEquals(13_250L, savedState["time"])

        settingsState.value = settingsState.value.copy(isSavePlayTime = false)
        runCurrent()
        assertEquals(0L, savedState["time"])
        position = 15_250L
        advanceTimeBy(2_000L)
        runCurrent()
        assertEquals(0L, savedState["time"])
    }

    @Test
    fun backwardSeekKeepsPeriodicCheckpointsAndRestoresLatestPosition() = regression {
        val enabled = AppSetting(isSavePlayTime = true)
        createController(enabled)
        controller.playInList("main", listOf(a, b), 0)
        runCurrent()
        position = 90_000L
        advanceTimeBy(2_000L)
        runCurrent()
        assertEquals(90_000L, savedState["time"])

        controller.seekTo(10_000L)
        assertEquals(10_000L, savedState["time"])
        val snapshotsBeforeTicks = queueSnapshotWrites
        position = 12_000L
        advanceTimeBy(2_000L)
        runCurrent()
        assertEquals(12_000L, savedState["time"])
        assertEquals(snapshotsBeforeTicks, queueSnapshotWrites)

        // Rebuild from the periodic checkpoint, rather than destroy's final snapshot.
        val checkpoint = savedState.toMap()
        controller.destroy()
        savedState.clear()
        savedState.putAll(checkpoint)
        createController(enabled)
        assertEquals(12_000L, controller.progress.value.nowPlayTime)
        controller.play()
        runCurrent()
        assertEquals(12_000L, loads.last().startPositionMs)
    }

    @Test
    fun pauseAndDestroyCapturePositionBetweenProgressTicks() = regression {
        createController(AppSetting(isSavePlayTime = true))
        controller.playInList("main", listOf(a, b), 0)
        runCurrent()
        position = 750L
        assertEquals(0L, controller.progress.value.nowPlayTime)
        controller.pause()
        assertEquals(750L, savedState["time"])
        assertEquals(750L, controller.progress.value.nowPlayTime)

        controller.play()
        runCurrent()
        position = 875L
        controller.destroy()
        assertEquals(875L, savedState["time"])
    }

    @Test
    fun pauseWhileNextSongLoadsDoesNotCapturePreviousRequestsPosition() = regression {
        createController(AppSetting(isSavePlayTime = true))
        controller.playInList("main", listOf(a, b), 0)
        runCurrent()
        val gate = urlGate()
        coEvery { source.getMusicUrl(b, any()) } coAnswers { gate.await() }
        controller.playNext(isAuto = false)
        runCurrent()
        controller.seekTo(18_000L)
        position = 99_000L  // The retained old media item must not supply B's snapshot.
        controller.pause()
        assertCurrent(b)
        assertEquals(18_000L, savedState["time"])
        assertEquals(18_000L, controller.progress.value.nowPlayTime)
    }

    @Test
    fun disabledSavingRestoresSongWithoutRestoringTime() = regression {
        saveRestoreState(a, listOf(a, b), time = 45_000L)
        createController(AppSetting(isSavePlayTime = false))
        assertCurrent(a)
        assertEquals(0L, controller.progress.value.nowPlayTime)
        controller.play()
        runCurrent()
        assertEquals(0L, loads.single().startPositionMs)
        assertEquals(0L, savedState["time"])
    }

    @Test
    fun resumingPendingUrlReacquiresPreparationLock() = regression {
        createController()
        val gate = urlGate()
        coEvery { source.getMusicUrl(a, any()) } coAnswers { gate.await() }
        controller.playInList("main", listOf(a, b), 0)
        runCurrent()
        assertTrue(loads.isEmpty())
        controller.pause()
        verify(exactly = 1) { manager.cancelPreparingPlayback() }
        controller.play()
        verify(exactly = 2) { manager.beginPreparingPlayback(any()) }

        gate.complete(Result.success("https://audio.test/A"))
        runCurrent()
        assertEquals(listOf("A"), loads.map { it.title })
        assertTrue(loads.single().autoPlay)
        // Successful URL resolution transfers ownership to ExoPlayer; controller must
        // not release its preparation state before decoder BUFFERING/READY.
        verify(exactly = 0) { manager.endPreparingPlayback(loads.single().requestId) }
    }

    @Test
    fun completionHoldsPreparationBeforePostingTheNextTrackLookup() = regression {
        createController()
        controller.playInList("main", listOf(a, b), 0)
        runCurrent()
        val request = loads.single().requestId
        val nextUrl = urlGate()
        coEvery { source.getMusicUrl(b, any()) } coAnswers { nextUrl.await() }
        completion!!.invoke(request)
        // The main coroutine has not yet run; preparation already covers STATE_ENDED.
        verify(exactly = 2) { manager.beginPreparingPlayback(request) }
        assertCurrent(a)
        runCurrent()
        assertCurrent(b)
        assertEquals(1, loads.size)
        nextUrl.complete(Result.success("https://audio.test/B"))
        runCurrent()
        assertEquals(listOf("A", "B"), loads.map { it.title })
        assertNotEquals(request, loads.last().requestId)
        verify(exactly = 0) { manager.endPreparingPlayback(request) }
    }

    @Test
    fun timerExpiringBetweenCompletionAndQueuedNavigationCancelsPreparation() = regression {
        createController()
        controller.playInList("main", listOf(a, b), 0)
        runCurrent()
        val request = loads.single().requestId
        assertTrue(controller.startSleepTimer(1, finishCurrentTrack = true))
        runCurrent()
        completion!!.invoke(request)
        verify(exactly = 2) { manager.beginPreparingPlayback(request) }
        // Completion was eligible when posted, but the monotonic deadline may
        // expire before the main dispatcher executes queue navigation.
        elapsedRealtimeOffset = 60_001L
        runCurrent()
        assertCurrent(a)
        assertFalse(controller.isPlaying.value)
        assertEquals(SleepTimerState.Off, controller.sleepTimer.value)
        verify(exactly = 1) { manager.cancelPreparingPlayback() }
        assertEquals(1, loads.size)
    }

    @Test
    fun staleQueuedCompletionDoesNotAdvanceAfterUserPauseAndReplay() = regression {
        createController()
        controller.playInList("main", listOf(a, b), 0)
        runCurrent()
        val request = loads.single().requestId
        completion!!.invoke(request)
        controller.pause()
        controller.play()
        runCurrent()
        assertCurrent(a)
        assertTrue(controller.isPlaying.value)
        assertEquals(1, loads.size)
        verify(exactly = 1) { manager.cancelPreparingPlayback() }
    }

    @Test
    fun unresolvedScriptsHaveABoundedPreparationAndCanBeCancelledInDelayedSkip() = regression {
        // The old 110s full budget still applies when fast source switching is disabled.
        createController(AppSetting(fastToggleSource = false))
        val audio = urlGate()
        coEvery { source.getMusicUrl(a, any()) } coAnswers { audio.await() }
        controller.playInList("main", listOf(a, b), 0)
        runCurrent()
        assertTrue(loads.isEmpty())
        advanceTimeBy(110_001L)
        runCurrent()
        assertFalse(controller.isPlaying.value)
        // Failed request is still in its short auto-skip window, not stuck indefinitely.
        controller.pause()
        advanceTimeBy(6_000L)
        runCurrent()
        assertCurrent(a)
        assertTrue(loads.isEmpty())
        verify(atLeast = 1) { manager.cancelPreparingPlayback() }
    }

    @Test
    fun cachedArtworkIsIncludedWithInitialTitleAndNeverCarriedIntoNextTrack() = regression {
        val root = org.junit.rules.TemporaryFolder().apply { create() }
        try {
            val pic = "https://image.test/a.jpg"
            val bytes = byteArrayOf(1, 2, 3)
            every { context.cacheDir } returns root.root
            root.newFolder("covers").resolve("${a.id}.jpg").writeBytes(bytes)
            cachedState["@pic__${a.id}"] = pic
            createController()
            controller.playInList("main", listOf(a, b), 0)
            runCurrent()
            verify { manager.playUrl(any(), "A", any(), pic, any(), any(), any(), any(), bytes) }
            controller.playNext(isAuto = false)
            runCurrent()
            verify { manager.playUrl(any(), "B", any(), null, any(), any(), any(), any(), null) }
            verify(exactly = 0) { manager.updateArtwork(any(), any()) }
        } finally {
            root.delete()
        }
    }

    @Test
    fun resolvesArtworkWhileAudioUrlIsPending() = regression {
        val audio = urlGate()
        val pic = "content://test/cover"
        coEvery { source.getMusicUrl(a, any()) } coAnswers { audio.await() }
        coEvery { source.getPic(a) } returns Result.success(pic)
        createController()
        controller.playInList("main", listOf(a), 0)
        runCurrent()
        assertEquals(pic, controller.albumArt.value)
        assertTrue(loads.isEmpty())
        audio.complete(Result.success("https://audio.test/a"))
        runCurrent()
        verify { manager.playUrl(any(), "A", any(), pic, any(), any(), any(), any(), null) }
    }

    @Test
    fun delayedOldArtworkNeverBlocksAudioOrUpdatesTheNextRequest() = regression {
        createController(AppSetting(isSavePlayTime = true))
        val gate = urlGate()
        coEvery { source.getPic(a) } coAnswers {
            withContext(NonCancellable) { gate.await() }
        }
        controller.playInList("main", listOf(a, b), 0)
        runCurrent()
        assertEquals(listOf("A"), loads.map { it.title })
        assertTrue(controller.isPlaying.value)
        val request = loads.single().requestId
        // Optional artwork does not block the handoff; ExoPlayer alone releases
        // the preparation state after it enters BUFFERING/READY.
        verify(exactly = 1) { manager.beginPreparingPlayback(request) }
        verify(exactly = 0) { manager.endPreparingPlayback(request) }

        position = 2_000L
        advanceTimeBy(2_000L)
        runCurrent()
        assertEquals(2_000L, controller.progress.value.nowPlayTime)
        assertEquals(2_000L, savedState["time"])
        controller.playNext(isAuto = false)
        runCurrent()
        gate.complete(Result.success("https://image.test/obsolete.jpg"))
        runCurrent()
        assertCurrent(b)
        assertEquals(listOf("A", "B"), loads.map { it.title })
        assertNull(controller.albumArt.value)
        verify(exactly = 0) { manager.setMediaMetadata("A", any(), any()) }
        verify(exactly = 0) { manager.updateArtwork(any(), any()) }
    }

    @Test
    fun switchShowsPlainLyricCacheWhileAudioAndLyricRequestsWait() = regression {
        val cached = LyricInfo(lyric = "[00:00.00]cached B")
        cachedState["@lyric__${b.id}"] = Json.encodeToString(LyricInfo.serializer(), cached)
        val parser = LrcParser()
        every { lrcParser.fromLyricInfo(any()) } answers { parser.fromLyricInfo(firstArg()) }
        val audio = urlGate()
        val remoteLyric = CompletableDeferred<Result<LyricInfo>>()
        coEvery { source.getLyric(a) } returns Result.success(LyricInfo(lyric = "[00:00.00]track A"))
        coEvery { source.getLyric(b) } coAnswers { remoteLyric.await() }
        coEvery { source.getMusicUrl(b, any()) } coAnswers { audio.await() }
        createController()
        controller.playInList("main", listOf(a, b), 0)
        runCurrent()
        assertEquals("track A", controller.lyricLines.value.single().text)

        controller.playNext(isAuto = false)
        assertTrue(controller.lyricLines.value.isEmpty())
        runCurrent()
        assertEquals("cached B", controller.lyricLines.value.single().text)
        assertEquals(listOf("A"), loads.map { it.title })

        remoteLyric.complete(Result.failure(IllegalStateException("offline")))
        runCurrent()
        assertEquals("cached B", controller.lyricLines.value.single().text)
    }

    @Test
    fun freshLyricsCanArriveBeforeAudioAndIgnoreLateOldTrack() = regression {
        val parser = LrcParser()
        every { lrcParser.fromLyricInfo(any()) } answers { parser.fromLyricInfo(firstArg()) }
        val audio = urlGate()
        val lateLyric = CompletableDeferred<Result<LyricInfo>>()
        coEvery { source.getLyric(a) } coAnswers { withContext(NonCancellable) { lateLyric.await() } }
        coEvery { source.getLyric(b) } returns Result.success(LyricInfo(lyric = "[00:00.00]track B"))
        coEvery { source.getMusicUrl(b, any()) } coAnswers { audio.await() }
        createController()
        try {
            controller.playInList("main", listOf(a, b), 0)
            runCurrent()
            controller.playNext(isAuto = false)
            runCurrent()
            assertEquals(listOf("A"), loads.map { it.title })
            assertEquals("track B", controller.lyricLines.value.single().text)

            lateLyric.complete(Result.success(LyricInfo(lyric = "[00:00.00]late A")))
            runCurrent()
            assertEquals("track B", controller.lyricLines.value.single().text)
        } finally {
            lateLyric.cancel()
        }
    }

    @Test
    fun malformedLyricDoesNotInterruptPlaybackOrProgress() = regression {
        createController(AppSetting(isSavePlayTime = true))
        coEvery { source.getLyric(a) } returns Result.success(LyricInfo(lyric = "[00:00.00]bad lyric"))
        every { lrcParser.fromLyricInfo(any()) } throws IndexOutOfBoundsException("malformed role")
        controller.playInList("main", listOf(a, b), 0)
        runCurrent()
        assertTrue(controller.isPlaying.value)
        assertEquals(listOf("A"), loads.map { it.title })
        verify(exactly = 1) { lrcParser.fromLyricInfo(any()) }

        position = 2_000L
        advanceTimeBy(2_000L)
        runCurrent()
        assertEquals(2_000L, controller.progress.value.nowPlayTime)
        assertEquals(2_000L, savedState["time"])
        controller.playNext(isAuto = false)
        runCurrent()
        assertCurrent(b)
        assertTrue(controller.isPlaying.value)
        assertEquals(listOf("A", "B"), loads.map { it.title })
    }

    @Test
    fun savedPositionRestoresMatchingSongOnlyOnce() = regression {
        saveRestoreState(a, listOf(a, b), time = 37_000L)
        createController(AppSetting(isSavePlayTime = true))
        assertCurrent(a)
        assertTrue(loads.isEmpty())
        controller.play()
        runCurrent()
        assertEquals(37_000L, loads.single().startPositionMs)

        controller.playNext(isAuto = false)
        runCurrent()
        assertCurrent(b)
        assertEquals(0L, loads.last().startPositionMs)
        controller.playInList("main", listOf(a, b), 0)
        runCurrent()
        assertEquals(0L, loads.last().startPositionMs)
    }

    @Test
    fun savedPositionDoesNotMatchSameIdFromAnotherSource() = regression {
        saveRestoreState(a, listOf(a, b), time = 45_000L)
        createController(AppSetting(isSavePlayTime = true))
        val otherSource = a.copy(source = KnownSources.TX)
        controller.playInList("other", listOf(otherSource), 0)
        runCurrent()
        assertCurrent(otherSource)
        assertEquals(0L, loads.single().startPositionMs)
    }

    @Test
    fun savedPositionDoesNotMatchAnotherIdFromSameSource() = regression {
        saveRestoreState(a, listOf(a, b), time = 45_000L)
        createController(AppSetting(isSavePlayTime = true))
        controller.playInList("main", listOf(a, b), 1)
        runCurrent()
        assertCurrent(b)
        assertEquals(0L, loads.single().startPositionMs)
    }

    @Test
    fun lateOldUrlIgnoringCancellationCannotReplaceNewSong() = regression {
        createController()
        val oldUrl = urlGate()
        coEvery { source.getMusicUrl(a, any()) } coAnswers {
            withContext(NonCancellable) { oldUrl.await() }
        }
        controller.playInList("main", listOf(a, b, c), 0)
        runCurrent()
        assertTrue(loads.isEmpty())
        controller.playInList("main", listOf(a, b, c), 1)
        runCurrent()
        oldUrl.complete(Result.success("https://audio.test/obsolete-A"))
        runCurrent()
        advanceTimeBy(6_000L)
        runCurrent()
        assertCurrent(b)
        assertTrue(controller.isPlaying.value)
        assertEquals(listOf("B"), loads.map { it.title })
    }

    @Test
    fun lateOldUrlFailureCannotScheduleSkipOfNewSong() = regression {
        createController()
        val oldUrl = urlGate()
        coEvery { source.getMusicUrl(a, any()) } coAnswers {
            withContext(NonCancellable) { oldUrl.await() }
        }
        controller.playInList("main", listOf(a, b, c), 0)
        runCurrent()
        controller.playInList("main", listOf(a, b, c), 1)
        runCurrent()
        oldUrl.completeExceptionally(IllegalStateException("obsolete request failed"))
        runCurrent()
        advanceTimeBy(6_000L)
        runCurrent()
        assertCurrent(b)
        assertTrue(controller.isPlaying.value)
        assertEquals(listOf("B"), loads.map { it.title })
    }

    @Test
    fun cancellingOldUrlAwaitDoesNotScheduleSkipOfNewSong() = regression {
        createController()
        val oldUrl = urlGate()
        coEvery { source.getMusicUrl(a, any()) } coAnswers { oldUrl.await() }
        controller.playInList("main", listOf(a, b, c), 0)
        runCurrent()
        controller.playInList("main", listOf(a, b, c), 1)
        runCurrent()
        advanceTimeBy(6_000L)
        runCurrent()
        assertCurrent(b)
        assertTrue(controller.isPlaying.value)
        assertEquals(listOf("B"), loads.map { it.title })
    }

    @Test
    fun oldCompletionErrorAndDurationCallbacksAreRejectedByRequestId() = regression {
        createController()
        val queue = listOf(a, b, c)
        controller.playInList("main", queue, 0)
        runCurrent()
        val oldRequest = loads.single().requestId
        controller.playInList("main", queue, 1)
        runCurrent()
        val currentRequest = loads.last().requestId
        assertNotEquals(oldRequest, currentRequest)

        durationReady!!.invoke(oldRequest, 999_000L)
        assertEquals(120_000L, controller.progress.value.maxPlayTime)
        completion!!.invoke(oldRequest)
        playerError!!.invoke(oldRequest, "stale media error")
        runCurrent()
        advanceTimeBy(6_000L)
        runCurrent()
        assertCurrent(b)
        assertTrue(controller.isPlaying.value)
        assertEquals(listOf("A", "B"), loads.map { it.title })

        // The same callback path must still accept the live request.
        durationReady!!.invoke(currentRequest, 125_000L)
        assertEquals(125_000L, controller.progress.value.maxPlayTime)
        completion!!.invoke(currentRequest)
        runCurrent()
        assertCurrent(c)
    }

    @Test
    fun pauseCancelsDelayedSkipAfterCurrentRequestError() = regression {
        createController()
        controller.playInList("main", listOf(a, b), 0)
        runCurrent()
        playerError!!.invoke(loads.single().requestId, "current error")
        runCurrent()
        controller.pause()
        advanceTimeBy(6_000L)
        runCurrent()
        assertCurrent(a)
        assertFalse(controller.isPlaying.value)
        assertEquals(listOf("A"), loads.map { it.title })
    }

    @Test
    fun stopCancelsDelayedSkipAndRejectsOutstandingCallbacks() = regression {
        createController()
        controller.playInList("main", listOf(a, b), 0)
        runCurrent()
        val request = loads.single().requestId
        playerError!!.invoke(request, "current error")
        runCurrent()
        controller.stop()
        completion!!.invoke(request)
        durationReady!!.invoke(request, 999_000L)
        playerError!!.invoke(request, "late error after stop")
        advanceTimeBy(6_000L)
        runCurrent()
        assertNull(controller.currentMusicInfo.value)
        assertFalse(controller.isPlaying.value)
        assertEquals(PlaybackProgress(), controller.progress.value)
        assertEquals(listOf("A"), loads.map { it.title })
    }

    @Test
    fun switchingToUnknownDurationSongResetsAllProgressImmediately() = regression {
        createController()
        val unknownDuration = b.copy(interval = null)
        val queue = listOf(a, unknownDuration)
        controller.playInList("main", queue, 0)
        runCurrent()
        controller.seekTo(90_000L)
        durationReady!!.invoke(loads.single().requestId, 300_000L)
        assertEquals(90_000L, controller.progress.value.nowPlayTime)
        assertEquals(300_000L, controller.progress.value.maxPlayTime)

        controller.playNext(isAuto = false)
        // Assert before asynchronous URL loading as well as after the first player poll.
        assertEquals(PlaybackProgress(), controller.progress.value)
        runCurrent()
        assertCurrent(unknownDuration)
        assertEquals(PlaybackProgress(), controller.progress.value)
        assertEquals(0L, loads.last().durationMs)
        assertEquals(0L, loads.last().startPositionMs)
    }

    @Test
    fun queueKeysIdentifyActualOccurrencesAndNeverChangeLibrary() = regression {
        createController()
        controller.addToDefaultList(listOf(a, b, c))
        val library = controller.getDefaultList()
        val playlist = listOf(a, a, b, c)
        controller.playInList("main", playlist, 1)
        runCurrent()
        val initial = controller.playbackQueue.value
        val (first, second, third, fourth) = initial.regular
        assertEquals(second.key, initial.current!!.key)
        assertEquals(4, initial.regular.map { it.key }.toSet().size)
        assertTrue(initial.later.isEmpty())
        assertTrue(controller.removeQueueEntry(first.key))
        assertFalse(controller.removeQueueEntry(first.key))
        assertFalse(controller.removeQueueEntry(second.key))
        assertEquals(0, controller.playInfo.value.playerPlayIndex)
        assertEquals(listOf(second, third, fourth), controller.playbackQueue.value.regular)
        assertCurrent(a)
        controller.playNext(isAuto = false)
        runCurrent()
        assertEquals(third, controller.playbackQueue.value.current)
        controller.playPrev()
        runCurrent()
        assertEquals(second, controller.playbackQueue.value.current)
        assertEquals(listOf(a, a, b, c), playlist)
        assertEquals(library, controller.getDefaultList())
        // A delayed dismiss after starting a new queue cannot remove a same-song replacement.
        controller.playInList("main", playlist, 1)
        assertFalse(controller.removeQueueEntry(first.key))
        assertFalse(controller.removeQueueEntry(third.key))
        assertEquals(4, controller.playbackQueue.value.regular.size)
    }

    @Test
    fun removingSameIdFromAnotherSourceDoesNotTouchCurrentRecordingOrDefaultStorage() = regression {
        createController()
        val other = a.copy(source = "other", singer = "Different artist")
        val library = listOf(a, other, b)
        controller.replaceDefaultList(library)
        controller.playInList("default", library, 1)
        runCurrent()
        val snapshot = controller.playbackQueue.value
        assertTrue(controller.removeQueueEntry(snapshot.regular[0].key))
        assertCurrent(other)
        assertEquals(snapshot.regular[1], controller.playbackQueue.value.current)
        assertEquals(library, controller.getDefaultList())
        controller.playNext(false)
        assertCurrent(b)
    }

    @Test
    fun queueRequestsAreRealFifoOccurrencesNotCopiesOfTheRegularRows() = regression {
        createController()
        controller.playInList("main", listOf(a, b, c), 0)
        controller.addToTempPlayList(b)
        controller.addToTempPlayList(b)
        controller.addToTempPlayList(c)
        val before = controller.playbackQueue.value
        val (one, two, three) = before.later
        assertEquals(6, (before.later + before.regular).map { it.key }.toSet().size)
        assertTrue(controller.removeQueueEntry(two.key))
        controller.playNext(isAuto = false)
        assertEquals(one, controller.playbackQueue.value.current)
        assertFalse(controller.removeQueueEntry(one.key))
        assertEquals(listOf(three), controller.playbackQueue.value.later)
        assertTrue(controller.removeQueueEntry(before.regular[0].key)) // normal return anchor
        controller.playNext(isAuto = false)
        assertEquals(three, controller.playbackQueue.value.current)
        assertTrue(controller.playbackQueue.value.later.isEmpty())
        controller.playNext(isAuto = false)
        assertEquals(before.regular[1], controller.playbackQueue.value.current)
        assertFalse(controller.currentMusicInfo.value!!.isTempPlay)
        assertEquals(0, controller.playInfo.value.playerPlayIndex)
    }

    @Test
    fun selectingOccurrencePreservesOtherRequestsAndNeverClearsRealQueue() = regression {
        createController()
        controller.playInList("main", listOf(a, b, b, c), 0)
        controller.addToTempPlayList(c)
        controller.addToTempPlayList(a)
        val before = controller.playbackQueue.value
        assertTrue(controller.playQueueEntry(before.regular[2].key))
        assertEquals(before.regular[2], controller.playbackQueue.value.current)
        assertEquals(before.later, controller.playbackQueue.value.later)
        assertTrue(controller.playQueueEntry(before.later[1].key))
        assertEquals(before.later[1], controller.playbackQueue.value.current)
        assertEquals(listOf(before.later[0]), controller.playbackQueue.value.later)
        controller.playNext(false)
        assertEquals(before.later[0], controller.playbackQueue.value.current)
        controller.playNext(false)
        assertEquals(before.regular[3], controller.playbackQueue.value.current)
    }

    @Test
    fun reorderRequestsAndPromoteOneIntoRegularAtChosenPositionWithoutDoublePlay() = regression {
        createController()
        controller.replaceDefaultList(listOf(a, b, c))
        controller.playInList("default", controller.getDefaultList(), 0)
        runCurrent()
        controller.addToTempPlayList(c)
        controller.addToTempPlayList(b)
        controller.addToTempPlayList(a)
        val before = controller.playbackQueue.value
        val (x, y, z) = before.later
        val (first, second, third) = before.regular
        assertTrue(controller.moveQueueEntry(z.key, toLater = true, beforeKey = x.key))
        assertEquals(listOf(z, x, y), controller.playbackQueue.value.later)
        assertTrue(controller.moveQueueEntry(y.key, toLater = false, beforeKey = second.key))
        assertEquals(listOf(z, x), controller.playbackQueue.value.later)
        assertEquals(listOf(first.key, y.key, second.key, third.key), controller.playbackQueue.value.regular.map { it.key })
        assertEquals(listOf(a, b, c), controller.getDefaultList())
        for (expected in listOf(z, x, y, second, third)) {
            controller.playNext(false)
            assertEquals(expected.key, controller.playbackQueue.value.current!!.key)
        }
        assertTrue(controller.playbackQueue.value.later.isEmpty())
    }

    @Test
    fun draggingRegularWhileARequestPlaysKeepsExactDuplicateAnchorAndDoesNotRestart() = regression {
        createController()
        val library = listOf(a, a, b, c)
        controller.playInList("list", library, 1)
        controller.addToTempPlayList(c)
        controller.playNext(false)
        runCurrent()
        val loadCount = loads.size
        val before = controller.playbackQueue.value
        val (first, anchor, bRow, cRow) = before.regular
        assertTrue(controller.moveQueueEntry(first.key, false, null))
        assertTrue(controller.moveQueueEntry(cRow.key, false, bRow.key))
        assertEquals(listOf(anchor, cRow, bRow, first), controller.playbackQueue.value.regular)
        assertEquals(0, controller.playInfo.value.playerPlayIndex)
        assertEquals(before.current!!.key, controller.playbackQueue.value.current!!.key)
        assertEquals(loadCount, loads.size)
        assertEquals(listOf(a, a, b, c), library)
        controller.playNext(false)
        assertEquals(cRow, controller.playbackQueue.value.current)
    }

    @Test
    fun movingAnOrdinaryEntryPersistsOnlyTheSessionOrder() = regression {
        createController()
        controller.replaceDefaultList(listOf(a, b, c))
        controller.playInList("default", controller.getDefaultList(), 0)
        val rows = controller.playbackQueue.value.regular
        assertTrue(controller.moveQueueEntry(rows[2].key, false, rows[1].key))
        controller.destroy()
        createController()
        assertEquals(listOf(a, c, b), controller.playbackQueue.value.regular.map { it.song })
        assertEquals(listOf(a, b, c), controller.getDefaultList())
        assertCurrent(a)
        controller.playNext(false)
        assertCurrent(c)
    }

    @Test
    fun appendedRequestInAnEmptyRegularQueueReturnsAfterOtherRequests() = regression {
        createController()
        controller.playInList("main", listOf(a), 0)
        controller.addToTempPlayList(b)
        controller.addToTempPlayList(c)
        controller.playNext(false)
        val queue = controller.playbackQueue.value
        assertTrue(controller.removeQueueEntry(queue.regular.single().key))
        assertTrue(controller.moveQueueEntry(queue.later.single().key, false, null))
        assertTrue(controller.playbackQueue.value.later.isEmpty())
        controller.playNext(false)
        assertCurrent(c)
        assertEquals(queue.later.single().key, controller.playbackQueue.value.current!!.key)
        assertFalse(controller.currentMusicInfo.value!!.isTempPlay)
    }

    @Test
    fun dropRejectsCurrentDisappearedTargetAndMovingOrdinaryIntoRequestsAtomically() = regression {
        createController()
        controller.playInList("list", listOf(a, b, c), 0)
        controller.addToTempPlayList(b)
        val before = controller.playbackQueue.value
        val (first, second, third) = before.regular
        val requested = before.later.single()
        assertFalse(controller.moveQueueEntry(first.key, false, null))
        assertFalse(controller.moveQueueEntry(second.key, true, requested.key))
        assertFalse(controller.moveQueueEntry(requested.key, false, -9))
        assertFalse(controller.moveQueueEntry(second.key, false, third.key)) // already there
        assertFalse(controller.moveQueueEntry(requested.key, false, requested.key))
        assertEquals(before, controller.playbackQueue.value)
        controller.playNext(false) // gesture was in flight; request is now playing
        val after = controller.playbackQueue.value
        assertFalse(controller.moveQueueEntry(requested.key, false, null))
        assertEquals(after, controller.playbackQueue.value)
    }

    @Test
    fun deletingFromDefaultSessionSurvivesRestartWithoutChangingSavedDefaultPlaylist() = regression {
        createController()
        controller.addToDefaultList(listOf(a, b, c))
        controller.playInList("default", controller.getDefaultList(), 1)
        runCurrent()
        assertTrue(controller.removeQueueEntry(controller.playbackQueue.value.regular[0].key))
        controller.destroy()
        createController()
        assertEquals(listOf(a, b, c), controller.getDefaultList())
        val restored = controller.playbackQueue.value
        assertEquals(listOf(b, c), restored.regular.map { it.song })
        assertEquals(restored.regular.first(), restored.current)
        controller.playNext(false)
        assertCurrent(c)
    }

    @Test
    fun temporaryQueueReturnsToSongAfterMainQueueAnchor() = regression {
        createController()
        val temporary = song("temporary")
        controller.playInList("main", listOf(a, b, c), 1)
        runCurrent()
        controller.addToTempPlayList(temporary, "other-list")
        controller.playNext(isAuto = false)
        runCurrent()
        assertCurrent(temporary)
        assertTrue(controller.currentMusicInfo.value!!.isTempPlay)
        assertEquals(1, controller.playInfo.value.playerPlayIndex)
        assertEquals("main", controller.playInfo.value.playerListId)

        controller.playNext(isAuto = false)
        runCurrent()
        assertCurrent(c)
        assertFalse(controller.currentMusicInfo.value!!.isTempPlay)
        assertEquals("main", controller.currentMusicInfo.value!!.listId)
        assertEquals(2, controller.playInfo.value.playerPlayIndex)
        assertEquals(listOf("B", "temporary", "C"), loads.map { it.title })
    }

    @Test
    fun sleepTimerPausesAtDeadlineAndKeepsPlaybackPositionAndBothQueues() = regression {
        createController(AppSetting(isSavePlayTime = true))
        controller.playInList("main", listOf(a, b), 0)
        runCurrent()
        controller.addToTempPlayList(c)
        assertTrue(controller.startSleepTimer(1, finishCurrentTrack = false))
        advanceTimeBy(59_999L)
        runCurrent()
        assertEquals(SleepTimerState.CountingDown(1L), controller.sleepTimer.value)
        assertTrue(controller.isPlaying.value)

        position = 57_123L
        advanceTimeBy(1L)
        runCurrent()
        assertEquals(SleepTimerState.Off, controller.sleepTimer.value)
        assertFalse(controller.isPlaying.value)
        assertCurrent(a)
        assertEquals(57_123L, controller.progress.value.nowPlayTime)
        assertEquals(57_123L, savedState["time"])
        verify(exactly = 1) { manager.pause() }
        verify(exactly = 0) { manager.resetPlayback(clearMediaItems = true) }

        controller.play()
        assertEquals(57_123L, controller.lyricPlaybackPosition())
        assertEquals(listOf("A"), loads.map { it.title })
        controller.playNext(isAuto = false)
        runCurrent()
        assertCurrent(c)
        controller.playNext(isAuto = false)
        runCurrent()
        assertCurrent(b)
    }

    @Test
    fun sleepTimerWaitingIgnoresOldCallbacksAndTakesPriorityOverNextOrRepeat() = regression {
        createController(AppSetting(togglePlayMethod = MusicToggleModes.SINGLE_LOOP))
        controller.playInList("main", listOf(a, b), 0)
        runCurrent()
        val oldRequest = loads.single().requestId
        assertTrue(controller.startSleepTimer(1, finishCurrentTrack = true))
        controller.playNext(isAuto = false)
        runCurrent()
        val currentRequest = loads.last().requestId
        advanceTimeBy(60_000L)
        runCurrent()
        assertEquals(SleepTimerState.WaitingForTrack, controller.sleepTimer.value)

        completion!!.invoke(oldRequest)
        playbackPaused!!.invoke(oldRequest)
        playerError!!.invoke(oldRequest, "obsolete request")
        runCurrent()
        assertEquals(SleepTimerState.WaitingForTrack, controller.sleepTimer.value)
        assertTrue(controller.isPlaying.value)

        position = 120_000L
        completion!!.invoke(currentRequest)
        runCurrent()
        assertEquals(SleepTimerState.Off, controller.sleepTimer.value)
        assertFalse(controller.isPlaying.value)
        assertCurrent(b)
        assertEquals(position, controller.progress.value.nowPlayTime)
        assertEquals(listOf("A", "B"), loads.map { it.title })
    }

    @Test
    fun completionAfterElapsedDeadlineWinsEvenBeforeTickerRuns() = regression {
        createController()
        controller.playInList("main", listOf(a, b), 0)
        runCurrent()
        assertTrue(controller.startSleepTimer(1, finishCurrentTrack = true))
        runCurrent() // The next ticker is delayed; only the monotonic clock advances.
        elapsedRealtimeOffset = 60_001L
        assertEquals(SleepTimerState.CountingDown(60L), controller.sleepTimer.value)
        completion!!.invoke(loads.single().requestId)
        runCurrent()
        assertEquals(SleepTimerState.Off, controller.sleepTimer.value)
        assertFalse(controller.isPlaying.value)
        assertCurrent(a)
        verify(exactly = 1) { manager.pause() }
        verify(exactly = 1) { manager.beginPreparingPlayback(loads.single().requestId) }
    }

    @Test
    fun userPauseAndManualSwitchEndWaitingWithoutStoppingTheNextPlayback() = regression {
        createController()
        controller.playInList("main", listOf(a, b), 0)
        runCurrent()
        assertTrue(controller.startSleepTimer(1, finishCurrentTrack = true))
        advanceTimeBy(60_000L)
        runCurrent()
        assertEquals(SleepTimerState.WaitingForTrack, controller.sleepTimer.value)

        completion!!.invoke(loads.single().requestId)
        controller.pause()
        assertEquals(SleepTimerState.Off, controller.sleepTimer.value)
        controller.play()
        runCurrent()
        assertCurrent(a) // The queued completion belongs to playback before pause/replay.
        assertTrue(controller.isPlaying.value)

        assertTrue(controller.startSleepTimer(1, finishCurrentTrack = true))
        advanceTimeBy(60_000L)
        runCurrent()
        assertEquals(SleepTimerState.WaitingForTrack, controller.sleepTimer.value)
        controller.playNext(isAuto = false)
        runCurrent()
        assertEquals(SleepTimerState.Off, controller.sleepTimer.value)
        assertCurrent(b)
        assertTrue(controller.isPlaying.value)
    }

    @Test
    fun playerPauseOrTerminalErrorEndsWaitingAndAnErrorDoesNotAutoSkip() = regression {
        createController()
        controller.playInList("main", listOf(a, b), 0)
        runCurrent()
        val requestId = loads.single().requestId
        assertTrue(controller.startSleepTimer(1, finishCurrentTrack = true))
        advanceTimeBy(60_000L)
        runCurrent()
        assertEquals(SleepTimerState.WaitingForTrack, controller.sleepTimer.value)
        playbackPaused!!.invoke(requestId)
        assertEquals(SleepTimerState.Off, controller.sleepTimer.value)
        assertFalse(controller.isPlaying.value)
        verify(exactly = 0) { manager.pause() }

        controller.play()
        assertTrue(controller.startSleepTimer(1, finishCurrentTrack = true))
        advanceTimeBy(60_000L)
        runCurrent()
        assertEquals(SleepTimerState.WaitingForTrack, controller.sleepTimer.value)
        playerError!!.invoke(requestId, "current playback failed")
        advanceTimeBy(6_000L)
        runCurrent()
        assertEquals(SleepTimerState.Off, controller.sleepTimer.value)
        assertFalse(controller.isPlaying.value)
        assertCurrent(a)
        verify(exactly = 1) { manager.pause() }
    }

    @Test
    fun sleepTimerWithPendingUrlDoesNotWaitAndLateLoadStaysPaused() = regression {
        createController()
        val gate = urlGate()
        coEvery { source.getMusicUrl(a, any()) } coAnswers { gate.await() }
        controller.playInList("main", listOf(a, b), 0)
        runCurrent()
        controller.seekTo(18_000L)
        assertTrue(controller.startSleepTimer(1, finishCurrentTrack = true))
        advanceTimeBy(60_000L)
        runCurrent()
        assertEquals(SleepTimerState.Off, controller.sleepTimer.value)
        assertFalse(controller.isPlaying.value)
        assertCurrent(a)
        assertTrue(loads.isEmpty())

        gate.complete(Result.success("https://audio.test/A"))
        runCurrent()
        assertEquals(18_000L, loads.single().startPositionMs)
        assertFalse(loads.single().autoPlay)
        assertFalse(controller.isPlaying.value)
    }

    @Test
    fun sleepTimerRestoresPreferencesButNotCountdownAndOnlyPersistsValidStarts() = regression {
        createController(AppSetting(timeoutExit = " 35 ", timeoutExitPlayed = true))
        assertEquals(SleepTimerPreferences(35, true), controller.sleepTimerPreferences.value)
        assertEquals(SleepTimerState.Off, controller.sleepTimer.value)
        assertFalse(controller.startSleepTimer(0, finishCurrentTrack = false))
        assertTrue(controller.startSleepTimer(MAX_SLEEP_TIMER_MINUTES, finishCurrentTrack = false))
        assertFalse(controller.startSleepTimer(MAX_SLEEP_TIMER_MINUTES + 1, finishCurrentTrack = true))
        assertEquals(SleepTimerState.CountingDown(MAX_SLEEP_TIMER_MINUTES * 60L), controller.sleepTimer.value)
        runCurrent()
        assertEquals(SleepTimerPreferences(MAX_SLEEP_TIMER_MINUTES, false), controller.sleepTimerPreferences.value)
        controller.cancelSleepTimer()
        assertEquals(SleepTimerState.Off, controller.sleepTimer.value)
        assertEquals(SleepTimerPreferences(MAX_SLEEP_TIMER_MINUTES, false), controller.sleepTimerPreferences.value)
        assertEquals(listOf(SleepTimerPreferences(MAX_SLEEP_TIMER_MINUTES, false)), sleepTimerPreferenceWrites)
    }

    @Test
    fun replacingCancellingAndDestroyingSleepTimerDisarmItsOldTicker() = regression {
        createController()
        controller.playInList("main", listOf(a, b), 0)
        runCurrent()
        assertTrue(controller.startSleepTimer(1, finishCurrentTrack = false))
        advanceTimeBy(30_000L)
        assertTrue(controller.startSleepTimer(2, finishCurrentTrack = false))
        advanceTimeBy(35_000L)
        runCurrent()
        assertTrue(controller.isPlaying.value)
        assertEquals(SleepTimerState.CountingDown(85L), controller.sleepTimer.value)
        controller.cancelSleepTimer()
        advanceTimeBy(86_000L)
        runCurrent()
        assertTrue(controller.isPlaying.value)
        assertEquals(SleepTimerState.Off, controller.sleepTimer.value)

        assertTrue(controller.startSleepTimer(1, finishCurrentTrack = false))
        controller.destroy()
        advanceTimeBy(61_000L)
        runCurrent()
        assertEquals(SleepTimerState.Off, controller.sleepTimer.value)
        verify(exactly = 0) { manager.pause() }
    }

    private fun regression(block: suspend TestScope.() -> Unit) = runTest(dispatcher) {
        try {
            block()
        } finally {
            // Also release NonCancellable test requests when an assertion fails early.
            urlGates.forEach { it.cancel() }
            if (::controller.isInitialized) controller.destroy()
            runCurrent()
        }
    }

    @Test
    fun playbackAdjustmentsMergeWithoutOverwritingRecentlyEditedLyrics() = runTest(dispatcher) {
        createController()
        coEvery { settings.transformSettings(any()) } coAnswers {
            val transform = firstArg<AppSetting.() -> AppSetting>()
            settingsState.value = transform(settingsState.value)
            mockk(relaxed = true)
        }
        controller.setVolume(0.6f)
        controller.setPlaybackRate(1.25f)
        // Simulate another settings entry point having committed while writes are queued.
        settingsState.value = settingsState.value.copy(lyricFontSize = 22, lyricSeekEnabled = true)
        runCurrent()
        assertEquals(0.6f, settingsState.value.volume, 0.001f)
        assertEquals(1.25f, settingsState.value.playbackRate, 0.001f)
        assertEquals(22, settingsState.value.lyricFontSize)
        assertTrue(settingsState.value.lyricSeekEnabled)
        verify { manager.setVolume(0.6f) }
        verify { manager.setPlaybackSpeed(1.25f) }
    }

    private fun createController(value: AppSetting = AppSetting()) {
        settingsState = MutableStateFlow(value)
        coEvery { settings.getSettings() } coAnswers { settingsState.value }
        coEvery { settings.updateSleepTimerPreferences(any(), any()) } coAnswers {
            sleepTimerPreferenceWrites += SleepTimerPreferences(firstArg<Int>(), secondArg<Boolean>())
            settingsState.value = settingsState.value.copy(
                timeoutExit = firstArg<Int>().toString(),
                timeoutExitPlayed = secondArg<Boolean>(),
            )
        }
        every { settings.settingsFlow } returns settingsState
        controller = PlayerController(
            context = context,
            eventBus = mockk<EventBus>(relaxed = true),
            settingsManager = settings,
            exoPlayerManager = manager,
            aggregateSearch = aggregate,
            sourceRegistry = registry,
            lrcParser = lrcParser
        )
        dispatcher.scheduler.runCurrent()
    }

    private fun saveRestoreState(music: MusicInfo, queue: List<MusicInfo>, time: Long) {
        savedState["listId"] = "main"
        savedState["lastMusic"] = Json.encodeToString(MusicInfo.serializer(), music)
        savedState["musicList"] = Json.encodeToString(ListSerializer(MusicInfo.serializer()), queue)
        savedState["index"] = queue.indexOf(music)
        savedState["time"] = time
        savedState["maxTime"] = 180_000L
    }

    private fun assertCurrent(expected: MusicInfo) {
        assertEquals(expected, controller.currentMusicInfo.value?.musicInfo)
    }

    private fun urlGate() = CompletableDeferred<Result<String>>().also(urlGates::add)

    private fun preferences(values: MutableMap<String, Any?>): SharedPreferences {
        val preferences = mockk<SharedPreferences>(relaxed = true)
        val editor = mockk<SharedPreferences.Editor>(relaxed = true)
        every { preferences.getString(any(), any()) } answers {
            values[firstArg<String>()] as? String ?: secondArg<String?>()
        }
        every { preferences.getBoolean(any(), any()) } answers {
            values[firstArg<String>()] as? Boolean ?: secondArg<Boolean>()
        }
        every { preferences.getInt(any(), any()) } answers {
            values[firstArg<String>()] as? Int ?: secondArg<Int>()
        }
        every { preferences.getLong(any(), any()) } answers {
            values[firstArg<String>()] as? Long ?: secondArg<Long>()
        }
        every { preferences.edit() } returns editor
        every { editor.putString(any(), any()) } answers {
            if (firstArg<String>() == "musicList") queueSnapshotWrites++
            values[firstArg<String>()] = secondArg<String?>()
            editor
        }
        every { editor.putBoolean(any(), any()) } answers {
            values[firstArg<String>()] = secondArg<Boolean>()
            editor
        }
        every { editor.putInt(any(), any()) } answers {
            values[firstArg<String>()] = secondArg<Int>()
            editor
        }
        every { editor.putLong(any(), any()) } answers {
            values[firstArg<String>()] = secondArg<Long>()
            editor
        }
        every { editor.remove(any()) } answers {
            values.remove(firstArg<String>())
            editor
        }
        every { editor.clear() } answers {
            values.clear()
            editor
        }
        return preferences
    }

    private data class Load(
        val url: String,
        val title: String,
        val durationMs: Long,
        val requestId: Long,
        val startPositionMs: Long,
        val autoPlay: Boolean
    )

    private companion object {
        fun song(id: String, interval: String? = null) = MusicInfo(
            id = id,
            name = id,
            singer = "test artist",
            source = KnownSources.KW,
            interval = interval,
            meta = MusicInfoMetaOnline(songId = id, albumName = "test album")
        )
    }
}
