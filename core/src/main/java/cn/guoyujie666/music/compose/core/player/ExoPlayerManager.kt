package cn.guoyujie666.music.compose.core.player

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

import cn.guoyujie666.music.compose.core.setting.SettingsManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

@Singleton
class ExoPlayerManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settingsManager: SettingsManager
) {
    private val cacheDir = File(context.cacheDir, "media_cache").also { it.mkdirs() }
    private val cacheEvictor = AdjustablePlaybackCacheEvictor(
        playbackCacheLimitBytes(runCatching { runBlocking { settingsManager.getSettings().cacheSize } }.getOrDefault("500"))
    )
    private val cache by lazy {
        SimpleCache(cacheDir, cacheEvictor, StandaloneDatabaseProvider(context))
    }
    private val cacheScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val cacheDataSourceFactory: DataSource.Factory by lazy {
        val httpFactory = streamHttpFactory(timeoutMs = 20_000)
        val upstream = DataSource.Factory { LengthCheckedAudioDataSource(httpFactory.createDataSource()) }
        val cached = CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(upstream)
        DataSource.Factory {
            if (cacheEvictor.limitBytes == 0L) upstream.createDataSource()
            else cached.createDataSource()
        }
    }

    /** Read committed audio spans, rather than recursively counting unrelated resources. */
    suspend fun playbackCacheUsageBytes(): Long = withContext(Dispatchers.IO) { cache.cacheSpace }

    /** Never delete the directory of a live SimpleCache: its in-memory index stays active. */
    suspend fun clearPlaybackCache() = withContext(Dispatchers.IO) {
        synchronized(cache) {
            cache.keys.toList().forEach { cache.removeResource(it) }
        }
    }

    /** ProgressiveMediaSource uses the URI string as its cache key; no custom key is set. */
    internal suspend fun validateAudioCache(url: String, clearIncomplete: Boolean = true): Boolean {
        if (!url.startsWith("https://", ignoreCase = true) && !url.startsWith("http://", ignoreCase = true)) return true
        return withContext(Dispatchers.IO) { validatePlaybackCache(cache, url, clearIncomplete) }
    }

    internal suspend fun inspectCachedAudio(url: String) = withContext(Dispatchers.IO) {
        probeCachedAudio(cache, url)
    }

    @Suppress("DEPRECATION") // Match Media3's NETWORK wake mode during the URL-resolution gap.
    private val preparationLock = PlaybackPreparationLock(
        createWifiLock = {
            (context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager)
                ?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "lx-music:prepare-network")
        },
        createWakeLock = {
            (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)
                ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "lx-music:prepare")
        },
    )

    /**
     * A bound service may have been demoted while paused. Give it the foreground
     * preparation notification synchronously, while the initiating user action
     * still has permission to start foreground playback.
     * Installed and cleared by the phone MediaLibraryService on the main thread.
     */
    var onPreparationStarted: (() -> Unit)? = null

    /** MediaSession must reflect the genuine pending load even with the old timeline retained. */
    val preparingPlayback: StateFlow<Boolean> = preparationLock.preparing
    private val _bufferingPlayback = MutableStateFlow(false)
    internal val bufferingPlayback: StateFlow<Boolean> = _bufferingPlayback.asStateFlow()
    private val preparationScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var preparationTimeout: Job? = null

    fun beginPreparingPlayback(requestId: Long) {
        runCatching { preparationLock.begin(requestId) }
            .onFailure { Log.e("ExoPlayerManager", "Could not acquire preparation locks", it) }
        preparationTimeout?.cancel()
        preparationTimeout = preparationScope.launch {
            delay(PlaybackPreparationLock.TIMEOUT_MS)
            endPreparingPlayback(requestId)
        }
        // A connected MediaController does not prove the service is foreground.
        // Reassert the temporary notification on an existing service before resetPlayback()
        // drops Media3's own wake locks and before waiting for any network response.
        runCatching { onPreparationStarted?.invoke() }
            .onFailure { Log.w("ExoPlayerManager", "Could not promote pending playback service", it) }
        // Start while the playback command is still in the foreground. Waiting until
        // a script resolves the URL can race Android's background FGS start restriction.
        startPlaybackService()
    }

    fun endPreparingPlayback(requestId: Long) {
        if (!preparationLock.isPreparing(requestId)) return
        preparationTimeout?.cancel()
        preparationTimeout = null
        runCatching { preparationLock.end(requestId) }
            .onFailure { Log.e("ExoPlayerManager", "Could not release preparation locks", it) }
    }

    fun cancelPreparingPlayback() {
        preparationTimeout?.cancel()
        preparationTimeout = null
        runCatching { preparationLock.cancel() }
            .onFailure { Log.e("ExoPlayerManager", "Could not cancel preparation locks", it) }
    }

    val exoPlayer: ExoPlayer = ExoPlayer.Builder(context)
        .setMediaSourceFactory(ProgressiveMediaSource.Factory(cacheDataSourceFactory))
        // Streaming audio needs the Wi-Fi radio as well as the CPU while screen-off.
        .setWakeMode(C.WAKE_MODE_NETWORK)
        .build()
        .apply {
            playWhenReady = false
            repeatMode = Player.REPEAT_MODE_OFF
        }

    var onPlayerError: ((Long, String) -> Unit)? = null
    internal var onStreamReady: ((Long) -> Unit)? = null
    internal var onStreamQualityFailure: ((Long, String) -> Boolean)? = null
    var onDurationReady: ((Long, Long) -> Unit)? = null
    var onCompletion: ((Long) -> Unit)? = null
    internal var onSeekAdjusted: ((Long, Long) -> Unit)? = null
    internal var onPlaybackPaused: ((Long) -> Unit)? = null

    var currentRequestId: Long? = null
        private set

    private var serviceStarted = false
    private var lastDuration = 0L
    private var playbackGeneration = 0L
    private var requestListener: Player.Listener? = null
    private var completionNotified = false

    // Media3 drops its CPU lock while hardware offload is sleeping. Keep that lock
    // covered only while a countdown must pause audio at a specific time.
    private var sleepTimerCountingDown = false
    private var audioOffloaded = false
    private var offloadTimerWakeLock: PowerManager.WakeLock? = null

    init {
        installOffloadTimerWakeLockListener()
        cacheScope.launch {
            settingsManager.settingsFlow
                .map { playbackCacheLimitBytes(it.cacheSize) }
                .distinctUntilChanged()
                .collect { limit -> cacheEvictor.resize(cache, limit) }
        }
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    private fun installOffloadTimerWakeLockListener() {
        val listener = object : Player.Listener, ExoPlayer.AudioOffloadListener {
            // A seek or network interruption may buffer again after initial READY.
            // Media3 onEvents reports the consistent state after related callbacks.
            override fun onEvents(player: Player, events: Player.Events) {
                _bufferingPlayback.value = player.playWhenReady && player.playbackState == Player.STATE_BUFFERING
            }
            override fun onPlaybackStateChanged(playbackState: Int) = updateOffloadTimerWakeLock()
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) = updateOffloadTimerWakeLock()
            override fun onSleepingForOffloadChanged(isSleepingForOffload: Boolean) {
                updateOffloadTimerWakeLock()
                logLyricTimingAudioState("offload sleep changed")
            }

            override fun onOffloadedPlayback(isOffloadedPlayback: Boolean) {
                audioOffloaded = isOffloadedPlayback
                logLyricTimingAudioState("audio output changed")
            }
        }
        exoPlayer.addListener(listener)
        exoPlayer.addAudioOffloadListener(listener)
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    private fun logLyricTimingAudioState(event: String) {
        if (!Log.isLoggable("LxLyricClock", Log.DEBUG)) return
        val format = exoPlayer.audioFormat
        Log.d("LxLyricClock", "$event: mime=${format?.sampleMimeType} sampleRate=${format?.sampleRate} " +
            "bitrate=${format?.bitrate} speed=${exoPlayer.playbackParameters.speed} " +
            "offloaded=$audioOffloaded sleeping=${exoPlayer.isSleepingForOffload}")
    }

    internal fun setSleepTimerCountingDown(countingDown: Boolean) {
        sleepTimerCountingDown = countingDown
        updateOffloadTimerWakeLock()
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    private fun updateOffloadTimerWakeLock() {
        val shouldHold = sleepTimerCountingDown && exoPlayer.playWhenReady && exoPlayer.isSleepingForOffload &&
            (exoPlayer.playbackState == Player.STATE_READY || exoPlayer.playbackState == Player.STATE_BUFFERING)
        runCatching<Unit> {
            if (shouldHold) {
                val lock = offloadTimerWakeLock ?: (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)
                    ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "lx-music:sleep-timer")
                    ?.also { offloadTimerWakeLock = it }
                if (lock?.isHeld == false) lock.acquire()
            } else {
                offloadTimerWakeLock?.let { if (it.isHeld) it.release() }
            }
        }.onFailure { Log.e("ExoPlayerManager", "Could not update sleep timer wake lock", it) }
    }

    private var controllerFuture: ListenableFuture<MediaController>? = null

    /**
     * Start the playback service by connecting a MediaController.
     * This triggers Media3's internal notification infrastructure —
     * DefaultMediaNotificationProvider posts the foreground notification,
     * and the system registers the MediaSession for media controls (Xiaomi Miao Play, etc.)
     */
    fun startPlaybackService() {
        if (serviceStarted) return
        try {
            val serviceClass = Class.forName("cn.guoyujie666.music.compose.core.player.MusicPlaybackService")
            val intent = Intent(context, serviceClass)
            if (preparingPlayback.value) intent.action = "cn.guoyujie666.music.compose.PREPARE_PLAYBACK"
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
            serviceStarted = true
            val sessionToken = SessionToken(context, ComponentName(context, serviceClass))
            val future = MediaController.Builder(context, sessionToken).buildAsync()
            controllerFuture = future
            future.addListener({
                runCatching { future.get() }.onFailure { e ->
                    Log.w("ExoPlayerManager", "Could not connect playback service", e)
                    if (controllerFuture === future) onPlaybackServiceDestroyed()
                }
            }, java.util.concurrent.Executor { runnable ->
                Handler(Looper.getMainLooper()).post(runnable)
            })
        } catch (e: Exception) {
            // A rejected foreground-service start must not poison subsequent attempts
            // or fail a playback request whose audio can otherwise be prepared.
            onPlaybackServiceDestroyed()
            Log.w("ExoPlayerManager", "Could not start playback service", e)
        }
    }

    fun onPlaybackServiceDestroyed() {
        serviceStarted = false
        val future = controllerFuture
        controllerFuture = null
        runCatching { future?.let { MediaController.releaseFuture(it) } }
    }

    fun stopPlaybackService() {
        onPlaybackServiceDestroyed()
        try {
            val intent = Intent(context, Class.forName("cn.guoyujie666.music.compose.core.player.MusicPlaybackService"))
            context.stopService(intent)
        } catch (_: Exception) {}
    }

    /** Load only the current song; system skips are intercepted by the service. */
    fun playUrl(
        url: String,
        title: String = "",
        artist: String = "",
        albumArtUrl: String? = null,
        durationMs: Long = 0L,
        requestId: Long = 0L,
        startPositionMs: Long = 0L,
        autoPlay: Boolean = true,
        artworkBytes: ByteArray? = null,
    ) {
        if (autoPlay && !preparationLock.isPreparing(requestId)) beginPreparingPlayback(requestId)
        val existingMetadata = if (requestId == currentRequestId) exoPlayer.currentMediaItem?.mediaMetadata else null
        invalidatePlaybackRequest()
        currentRequestId = requestId
        val generation = playbackGeneration
        val mediaId = "request:$requestId:$generation"
        val metadata = existingMetadata ?: buildMediaMetadata(title, artist, albumArtUrl, durationMs, artworkBytes)
        val mediaItem = MediaItem.Builder()
            .setUri(url)
            .setMediaId(mediaId)
            .setMediaMetadata(metadata)
            .build()
        val listener = createRequestListener(requestId, generation, mediaId)
        requestListener = listener
        exoPlayer.addListener(listener)
        exoPlayer.playWhenReady = autoPlay
        exoPlayer.setMediaItem(mediaItem, startPositionMs.coerceAtLeast(0L))
        exoPlayer.prepare()
        // Media3 1.11's wake/Wi-Fi lock acquisitions are posted to its internal
        // handler. Entering BUFFERING can be synchronous, before those locks
        // actually arrive. Keep our bounded bridge until READY, cancellation or
        // expiry so initial decoder/network preparation has continuous coverage.
        if (!autoPlay || exoPlayer.playbackState == Player.STATE_READY) endPreparingPlayback(requestId)
        startPlaybackService()
    }

    fun setMediaMetadata(title: String, artist: String, albumArtUrl: String?) {
        val currentItem = exoPlayer.currentMediaItem ?: return
        val metadata = buildMediaMetadata(
            title, artist, albumArtUrl,
            exoPlayer.duration.coerceAtLeast(0L), currentItem.mediaMetadata.artworkData
        )
        exoPlayer.replaceMediaItem(
            exoPlayer.currentMediaItemIndex,
            currentItem.buildUpon().setMediaMetadata(metadata).build()
        )
    }

    /** Preserve any Bluetooth lyric update that arrived during the download. */
    fun updateArtwork(url: String, artworkBytes: ByteArray?) {
        if (currentRequestId == null) return
        val currentItem = exoPlayer.currentMediaItem ?: return
        val newMeta = currentItem.mediaMetadata.buildUpon()
            .setArtworkUri(android.net.Uri.parse(url))
            .setArtworkData(artworkBytes, androidx.media3.common.MediaMetadata.PICTURE_TYPE_FRONT_COVER)
            .build()
        exoPlayer.replaceMediaItem(
            exoPlayer.currentMediaItemIndex,
            currentItem.buildUpon().setMediaMetadata(newMeta).build()
        )
    }

    /**
     * Build MediaMetadata with all fields that Media3's compat layer needs:
     * - title/artist → METADATA_KEY_TITLE / METADATA_KEY_ARTIST
     * - artworkUri → METADATA_KEY_ART_URI (for apps that prefer URI)
     * - artworkData → METADATA_KEY_ALBUM_ART (Bitmap, required by Xiaomi)
     * - durationMs → METADATA_KEY_DURATION (set via extras since setDurationMs not available in 1.10)
     */
    private fun buildMediaMetadata(
        title: String,
        artist: String,
        albumArtUrl: String?,
        durationMs: Long,
        artData: ByteArray?,
    ): androidx.media3.common.MediaMetadata {
        val builder = androidx.media3.common.MediaMetadata.Builder()
            .setTitle(title.ifEmpty { "LX Music" })
            .setArtist(artist.ifEmpty { null })
            .setIsBrowsable(false)
            .setIsPlayable(true)
        if (albumArtUrl != null) {
            builder.setArtworkUri(android.net.Uri.parse(albumArtUrl))
        }
        // Attach cached artwork bytes if available (Xiaomi reads ALBUM_ART bitmap)
        if (artData != null) {
            builder.setArtworkData(artData, androidx.media3.common.MediaMetadata.PICTURE_TYPE_FRONT_COVER)
        }
        // Duration in extras — Media3 compat maps this for PlaybackState
        if (durationMs > 0) {
            builder.setExtras(android.os.Bundle().apply { putLong("android.media.metadata.DURATION", durationMs) })
        }
        return builder.build()
    }

    fun play() {
        when (exoPlayer.playbackState) {
            Player.STATE_ENDED -> {
                // Replaying the finished track from its beginning is a new playback pass.
                completionNotified = false
                exoPlayer.seekTo(0L)
                exoPlayer.prepare()
            }
            // After a playback error the item is IDLE; it only resumes after prepare().
            Player.STATE_IDLE -> if (exoPlayer.mediaItemCount > 0) exoPlayer.prepare()
        }
        exoPlayer.play()
    }
    fun pause() { exoPlayer.pause() }
    fun stop() { cancelPreparingPlayback(); exoPlayer.stop(); stopPlaybackService() }

    /**
     * Invalidate the old request and stop its audio without tearing down the service.
     * Keep the media item while resolving the next URL: an empty timeline makes Media3
     * remove the notification. playUrl replaces it once the new request is ready.
     * Explicit stop/destroy still clear the item and dismiss the notification.
     */
    fun resetPlayback(clearMediaItems: Boolean = true) {
        if (clearMediaItems) cancelPreparingPlayback()
        invalidatePlaybackRequest()
        exoPlayer.stop()
        if (clearMediaItems) exoPlayer.clearMediaItems()
    }

    private fun invalidatePlaybackRequest() {
        playbackGeneration++
        currentRequestId = null
        requestListener?.let { exoPlayer.removeListener(it) }
        requestListener = null
        lastDuration = 0L
        completionNotified = false
    }
    fun seekTo(ms: Long) { exoPlayer.seekTo(ms) }
    fun setVolume(vol: Float) { exoPlayer.volume = vol }
    fun setPlaybackSpeed(rate: Float) { exoPlayer.setPlaybackSpeed(rate) }

    @androidx.annotation.OptIn(UnstableApi::class)
    fun setAudioOffloadEnabled(enabled: Boolean) {
        val parameters = exoPlayer.trackSelectionParameters
        val offloadMode = if (enabled) {
            AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_ENABLED
        } else {
            AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED
        }
        if (parameters.audioOffloadPreferences.audioOffloadMode == offloadMode) return
        exoPlayer.trackSelectionParameters = parameters.buildUpon()
            .setAudioOffloadPreferences(
                parameters.audioOffloadPreferences.buildUpon()
                    .setAudioOffloadMode(offloadMode)
                    .build()
            )
            .build()
    }

    val isPlaying: Boolean get() = exoPlayer.isPlaying
    /** Applied player speed, not the desired preference awaiting decoder/offload negotiation. */
    val actualPlaybackSpeed: Float get() = exoPlayer.playbackParameters.speed
    val duration: Long get() {
        val d = exoPlayer.duration
        if (d > 0) return d
        // Some streams don't report duration to ExoPlayer's MediaSource directly.
        // contentDuration may be available from the container metadata.
        val cd = exoPlayer.contentDuration
        return if (cd != androidx.media3.common.C.TIME_UNSET) cd else 0L
    }
    val currentPosition: Long get() = exoPlayer.currentPosition

    private fun checkAndNotifyDuration(requestId: Long) {
        val d = duration
        if (d > 0 && d != lastDuration) {
            lastDuration = d
            onDurationReady?.invoke(requestId, d)
        }
    }

    private fun createRequestListener(requestId: Long, generation: Long, mediaId: String): Player.Listener =
        object : Player.Listener {
            private fun isCurrent(): Boolean =
                currentRequestId == requestId && playbackGeneration == generation &&
                    exoPlayer.currentMediaItem?.mediaId == mediaId

            override fun onPlaybackStateChanged(state: Int) {
                if (!isCurrent()) return
                // Leaving the ended state (seek back or replay) arms the next completion.
                if (state != Player.STATE_ENDED) completionNotified = false
                if (state == Player.STATE_READY) {
                    endPreparingPlayback(requestId)
                    checkAndNotifyDuration(requestId)
                    logLyricTimingAudioState("decoder ready")
                    onStreamReady?.invoke(requestId)
                }
                if (state == Player.STATE_ENDED && !completionNotified) {
                    completionNotified = true
                    onCompletion?.invoke(requestId)
                }
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int,
            ) {
                if (isCurrent() && reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT) {
                    onSeekAdjusted?.invoke(requestId, newPosition.positionMs)
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isCurrent() && isPlaying) checkAndNotifyDuration(requestId)
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (!playWhenReady && isCurrent()) onPlaybackPaused?.invoke(requestId)
            }

            override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                if (isCurrent() && reason == Player.TIMELINE_CHANGE_REASON_SOURCE_UPDATE) {
                    checkAndNotifyDuration(requestId)
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (!isCurrent()) return
                val detail = "${error.localizedMessage ?: "Playback error"} (code=${error.errorCode})"
                Log.e("ExoPlayer", "Playback error: $detail", error)
                if (isPlaybackQualityFailure(error) && onStreamQualityFailure?.invoke(requestId, detail) == true) return
                onPlayerError?.invoke(requestId, detail)
            }
        }

    fun release() {
        cacheScope.cancel()
        preparationScope.cancel()
        setSleepTimerCountingDown(false)
        cancelPreparingPlayback()
        stopPlaybackService()
        exoPlayer.release()
    }
}
