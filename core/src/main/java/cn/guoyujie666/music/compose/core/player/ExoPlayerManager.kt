package cn.guoyujie666.music.compose.core.player

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

import cn.guoyujie666.music.compose.core.audio.SoundEffectController
import cn.guoyujie666.music.compose.core.setting.SettingsManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@androidx.annotation.OptIn(UnstableApi::class)
@Singleton
class ExoPlayerManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settingsManager: SettingsManager,
    private val soundEffectController: SoundEffectController,
) {
    @Volatile private var userRequestedAudioOffload: Boolean = false
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cacheLock = Any()
    private val cacheDir: File by lazy { File(context.cacheDir, "media_cache") }
    @Volatile private var simpleCache: SimpleCache? = null
    @Volatile private var configuredCacheSizeMb: Long = DEFAULT_CACHE_SIZE_MB

    private fun getOrCreateCache(): SimpleCache = synchronized(cacheLock) {
        simpleCache?.let { return it }
        cacheDir.mkdirs()
        val sizeMb = configuredCacheSizeMb.coerceIn(50L, 4096L)
        SimpleCache(
            cacheDir,
            LeastRecentlyUsedCacheEvictor(sizeMb * 1024L * 1024L),
            StandaloneDatabaseProvider(context),
        ).also { simpleCache = it }
    }

    private val upstreamHttpFactory by lazy { streamHttpFactory(timeoutMs = 20_000) }

    /**
     * Deferred DataSource.Factory so SimpleCache SQLite/disk initialization happens on
     * ExoPlayer's background loader thread on first stream rather than blocking cold-start Main thread.
     */
    private val deferredCacheDataSourceFactory = DataSource.Factory {
        val cache = runCatching { getOrCreateCache() }
            .onFailure { Log.w("ExoPlayerManager", "SimpleCache init failed, streaming uncached", it) }
            .getOrNull()
        val upstreamFactory = DataSource.Factory {
            LengthCheckedAudioDataSource(upstreamHttpFactory.createDataSource())
        }
        if (cache == null) {
            upstreamFactory.createDataSource()
        } else {
            CacheDataSource.Factory()
                .setCache(cache)
                .setUpstreamDataSourceFactory(upstreamFactory)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
                .createDataSource()
        }
    }

    /** Safely clears all entries from the live SimpleCache without corrupting its open index. */
    suspend fun clearMediaCache(): Long = withContext(Dispatchers.IO) {
        synchronized(cacheLock) {
            val liveCache = simpleCache
            if (liveCache != null) {
                runCatching {
                    liveCache.keys.toList().forEach { key -> liveCache.removeResource(key) }
                }.onFailure { Log.w("ExoPlayerManager", "Failed clearing live SimpleCache", it) }
                liveCache.cacheSpace
            } else {
                runCatching {
                    if (cacheDir.exists()) cacheDir.listFiles()?.forEach { it.deleteRecursively() }
                }.onFailure { Log.w("ExoPlayerManager", "Failed clearing media_cache directory", it) }
                directorySizeBytes(cacheDir)
            }
        }
    }

    suspend fun mediaCacheSizeBytes(): Long = withContext(Dispatchers.IO) {
        synchronized(cacheLock) {
            simpleCache?.cacheSpace ?: directorySizeBytes(cacheDir)
        }
    }

    private fun directorySizeBytes(dir: File): Long {
        if (!dir.exists()) return 0L
        return dir.walkTopDown().sumOf { if (it.isFile) it.length() else 0L }
    }

    /** ProgressiveMediaSource uses the URI string as its cache key; no custom key is set. */
    internal suspend fun validateAudioCache(url: String, clearIncomplete: Boolean = true): Boolean {
        if (!url.startsWith("https://", ignoreCase = true) && !url.startsWith("http://", ignoreCase = true)) return true
        return withContext(Dispatchers.IO) { validatePlaybackCache(getOrCreateCache(), url, clearIncomplete) }
    }

    internal suspend fun inspectCachedAudio(url: String) = withContext(Dispatchers.IO) {
        probeCachedAudio(getOrCreateCache(), url)
    }

    private val preparationLock = PlaybackPreparationLock {
        (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "lx-music:prepare")
    }

    fun beginPreparingPlayback(requestId: Long) {
        runCatching { preparationLock.begin(requestId) }
            .onFailure { Log.e("ExoPlayerManager", "Could not acquire preparation wake lock", it) }
    }

    fun endPreparingPlayback(requestId: Long) {
        runCatching { preparationLock.end(requestId) }
            .onFailure { Log.e("ExoPlayerManager", "Could not release preparation wake lock", it) }
    }

    fun cancelPreparingPlayback() {
        runCatching { preparationLock.cancel() }
            .onFailure { Log.e("ExoPlayerManager", "Could not cancel preparation wake lock", it) }
    }

    private val renderersFactory = object : DefaultRenderersFactory(context) {
        override fun buildAudioSink(
            context: Context,
            enableFloatOutput: Boolean,
            enableAudioTrackPlaybackParams: Boolean,
        ): AudioSink = DefaultAudioSink.Builder(context)
            .setEnableFloatOutput(true)
            .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
            .setAudioProcessors(arrayOf(soundEffectController.audioProcessor))
            .build()
    }

    val exoPlayer: ExoPlayer = ExoPlayer.Builder(context, renderersFactory)
        .setMediaSourceFactory(ProgressiveMediaSource.Factory(deferredCacheDataSourceFactory))
        // Streaming audio needs the Wi-Fi radio as well as the CPU while screen-off.
        .setWakeMode(C.WAKE_MODE_NETWORK)
        .build()
        .apply {
            playWhenReady = false
            repeatMode = Player.REPEAT_MODE_OFF
        }

    var onPlayerError: ((Long, String) -> Unit)? = null
    internal var onStreamReady: ((Long) -> Unit)? = null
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
    private var offloadTimerWakeLock: PowerManager.WakeLock? = null

    init {
        installOffloadTimerWakeLockListener()
        ioScope.launch {
            val sizeMb = runCatching { settingsManager.getSettings().cacheSize }
                .getOrNull()?.toLongOrNull()
                ?: DEFAULT_CACHE_SIZE_MB
            configuredCacheSizeMb = sizeMb
        }
        ioScope.launch {
            soundEffectController.settings.collect { sfx ->
                withContext(Dispatchers.Main) {
                    applyEffectiveAudioOffload(userRequestedAudioOffload && !sfx.isActive)
                }
            }
        }
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    private fun installOffloadTimerWakeLockListener() {
        val listener = object : Player.Listener, ExoPlayer.AudioOffloadListener {
            override fun onPlaybackStateChanged(playbackState: Int) = updateOffloadTimerWakeLock()
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) = updateOffloadTimerWakeLock()
            override fun onSleepingForOffloadChanged(isSleepingForOffload: Boolean) = updateOffloadTimerWakeLock()
        }
        exoPlayer.addListener(listener)
        exoPlayer.addAudioOffloadListener(listener)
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
        serviceStarted = true
        // Start the service explicitly first (required for foreground service on O+)
        val serviceClass = Class.forName("cn.guoyujie666.music.compose.core.player.MusicPlaybackService")
        val intent = Intent(context, serviceClass)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            context.startForegroundService(intent)
        } else {
            context.startService(intent)
        }
        // Then connect via MediaController — this tells Media3 to post the notification
        val sessionToken = SessionToken(context, ComponentName(context, serviceClass))
        controllerFuture = MediaController.Builder(context, sessionToken)
            .buildAsync()
        controllerFuture?.addListener({
            Log.d("ExoPlayerManager", "MediaController connected")
        }, MoreExecutors.directExecutor())
    }

    fun stopPlaybackService() {
        serviceStarted = false
        try {
            controllerFuture?.let { MediaController.releaseFuture(it) }
            controllerFuture = null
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
        // ExoPlayer now owns the playback locks; do not wait for lyrics or artwork.
        endPreparingPlayback(requestId)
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
        userRequestedAudioOffload = enabled
        applyEffectiveAudioOffload(enabled && !soundEffectController.settings.value.isActive)
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    private fun applyEffectiveAudioOffload(enabled: Boolean) {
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
                    checkAndNotifyDuration(requestId)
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
                onPlayerError?.invoke(requestId, detail)
            }
        }

    fun release() {
        setSleepTimerCountingDown(false)
        cancelPreparingPlayback()
        stopPlaybackService()
        ioScope.cancel()
        exoPlayer.release()
        synchronized(cacheLock) {
            runCatching { simpleCache?.release() }
            simpleCache = null
        }
    }

    companion object {
        private const val DEFAULT_CACHE_SIZE_MB = 500L
    }
}
