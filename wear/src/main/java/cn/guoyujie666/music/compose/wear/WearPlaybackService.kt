package cn.guoyujie666.music.compose.wear

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Bundle
import android.os.Process
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import cn.guoyujie666.music.compose.core.audio.SoundEffectController
import cn.guoyujie666.music.compose.core.model.MusicInfoMetaOnline
import cn.guoyujie666.music.compose.core.player.SleepTimerState
import cn.guoyujie666.music.compose.wear.download.WearPlaybackCacheManager
import cn.guoyujie666.music.compose.wear.download.wearDownloadQualityOptions
import cn.guoyujie666.music.compose.wear.settings.WearSettingsController
import cn.guoyujie666.music.compose.wear.system.LxWearTileService
import cn.guoyujie666.music.compose.wear.system.WearOngoingActivityHelper
import cn.guoyujie666.music.compose.wear.userapi.WearUserApiController
import cn.guoyujie666.music.compose.wear.userapi.WearResolveUrlResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield

@OptIn(UnstableApi::class)
@AndroidEntryPoint
class WearPlaybackService : MediaSessionService() {
    @Inject internal lateinit var cacheManager: WearPlaybackCacheManager
    @Inject internal lateinit var settingsController: WearSettingsController
    @Inject internal lateinit var soundEffectController: SoundEffectController

    @Inject internal lateinit var streams: WearStreamResolver
    @Inject internal lateinit var songQualities: WearSongQualities
    private data class QualityChange(val original: MediaItem, val quality: String, val position: Long)
    private var qualityChange: QualityChange? = null
    @Inject internal lateinit var userApiController: WearUserApiController
    private var artworkJob: Job? = null
    private var prefetchJob: Job? = null
    private var artworkItem: MediaItem? = null
    private var changingArtwork = false

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var player: ExoPlayer
    private lateinit var stateStore: WearPlaybackStateStore
    private lateinit var sleepTimer: WearSleepTimerController
    private lateinit var ongoingActivity: WearOngoingActivityHelper
    private var session: MediaSession? = null

    private var playMode: WearPlayMode = WearPlayMode.ListLoop
    private var audioOffloadEnabled: Boolean = false
    private var trackToken: Long = 1L
    private val failedIndices = mutableSetOf<Int>()

    override fun onCreate() {
        super.onCreate()
        stateStore = WearPlaybackStateStore(applicationContext)
        ongoingActivity = WearOngoingActivityHelper(applicationContext)
        val restored = stateStore.load()
        playMode = parseWearPlayMode(restored.playMode)
        audioOffloadEnabled = settingsController.isAudioOffloadEnabled()

        val notification = DefaultMediaNotificationProvider.Builder(this)
            .setChannelId("wear_music_playback")
            .setChannelName(R.string.now_playing)
            .build()
        notification.setSmallIcon(R.drawable.ic_launcher_foreground)
        setMediaNotificationProvider(notification)

        val upstream = cacheManager.buildDataSourceFactory()
        val sources = DataSource.Factory {
            ResolvingDataSource(upstream.createDataSource(), WearQueueResolver { song ->
                val result = streams.resolveSong(song)
                // A loader can resolve the next track while the current one is still playing.
                val resolved = result as? WearResolveUrlResult.Resolved
                val uri = resolved?.mediaItem?.forWatchNetwork()?.localConfiguration?.uri
                serviceScope.launch {
                    songQualities.recordStream(song.id, uri, resolved?.quality)
                    if (player.currentMediaItem?.mediaId == song.id) publishSessionExtras()
                }
                result
            })
        }
        val renderersFactory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: android.content.Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink = DefaultAudioSink.Builder(context)
                .setEnableFloatOutput(true)
                .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                .setAudioProcessors(arrayOf(soundEffectController.audioProcessor))
                .build()
        }
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 15_000,
                /* maxBufferMs = */ 45_000,
                /* bufferForPlaybackMs = */ 800,
                /* bufferForPlaybackAfterRebufferMs = */ 1_500,
            )
            .build()
        player = ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(DefaultMediaSourceFactory(sources))
            .setLoadControl(loadControl)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                /* handleAudioFocus= */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            // Let Wear OS route music to the built-in speaker when no headset is connected.
            .setSuppressPlaybackOnUnsuitableOutput(false)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        player.volume = WearSettingsController.softwareVolumeToGain(settingsController.getAppVolume())

        serviceScope.launch {
            soundEffectController.settings.collect {
                applyAudioOffload(audioOffloadEnabled)
            }
        }
        serviceScope.launch {
            settingsController.uiState
                .map { it.appVolume }
                .distinctUntilChanged()
                .collect { fraction ->
                    player.volume = WearSettingsController.softwareVolumeToGain(fraction)
                }
        }

        sleepTimer = WearSleepTimerController(
            context = applicationContext,
            scope = serviceScope,
            playingTrackToken = { trackToken.takeIf { player.playWhenReady && player.isPlaying } },
            onStopPlayback = { player.pause() },
        )

        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val previousToken = trackToken
                trackToken++
                qualityChange = qualityChange?.takeIf {
                    mediaItem?.mediaId == it.original.mediaId && mediaItem.streamQuality == it.quality
                }
                mediaItem?.let { songQualities.recordStream(it.mediaId, it.localConfiguration?.uri, it.streamQuality) }
                publishSessionExtras()
                updateSessionArtwork(mediaItem, trackToken)
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                    if (sleepTimer.shouldStopAtTrackEnd(previousToken)) {
                        player.pause()
                    }
                } else {
                    sleepTimer.onPlaybackInterrupted()
                }
                ongoingActivity.update(mediaItem?.mediaMetadata?.title?.toString(), player.isPlaying)
                persistCurrentState()
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) failedIndices.clear()
                ongoingActivity.update(player.currentMediaItem?.mediaMetadata?.title?.toString(), isPlaying)
                if (!isPlaying) {
                    sleepTimer.onPlaybackInterrupted()
                    persistCurrentState()
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState != Player.STATE_READY) return
                schedulePrefetchNextOnlineTrack()
                val change = qualityChange ?: return
                val item = player.currentMediaItem ?: return
                if (item.mediaId == change.original.mediaId && item.streamQuality == change.quality) {
                    songQualities.save(item.mediaId, change.quality)
                    qualityChange = null
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                android.util.Log.w("WearPlayer", "Audio failure: ${error.errorCodeName}")
                player.currentMediaItem?.mediaId?.let { streams.invalidateCache(it) }
                val change = qualityChange
                qualityChange = null
                if (change != null && player.currentMediaItem?.mediaId == change.original.mediaId) {
                    val token = trackToken
                    serviceScope.launch {
                        yield()
                        if (token != trackToken || player.playerError == null) return@launch
                        player.replaceCurrentStream(change.original, change.position)
                        Toast.makeText(this@WearPlaybackService, R.string.quality_switch_failed, Toast.LENGTH_SHORT).show()
                    }
                    return
                }
                failedIndices.add(player.currentMediaItemIndex)
                val next = player.nextMediaItemIndex
                if (!player.playWhenReady || !settingsController.isAutoSkipFailedEnabled() ||
                    next !in 0 until player.mediaItemCount || next in failedIndices
                ) {
                    player.pause()
                    return
                }
                // Do not restart a failed single-track loop or undo a user's pause.
                val token = trackToken
                serviceScope.launch {
                    yield()
                    if (token != trackToken || !player.playWhenReady || player.playerError == null) return@launch
                    player.seekToDefaultPosition(next)
                    player.prepare()
                }
            }

            override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
                persistCurrentState()
            }

            override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
                if (!changingArtwork && reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) failedIndices.clear()
                persistCurrentState()
            }
        })

        applyPlayMode(playMode)
        applyAudioOffload(audioOffloadEnabled)
        player.setPlaybackSpeed(restored.playbackSpeed.coerceIn(0.5f, 2.0f))

        val startup = buildStartupRestoredQueue(
            restored = restored,
            isNetworkAvailable = isNetworkAvailable(),
            savePlayTime = settingsController.isSavePlayTimeEnabled(),
        )
        if (startup.items.isNotEmpty()) {
            player.setMediaItems(startup.items, startup.startIndex, startup.startPositionMs)
            if (startup.shouldAutoPrepare) {
                player.prepare()
            }
            if (startup.shouldAutoPrepare && settingsController.isStartupAutoPlayEnabled()) {
                player.playWhenReady = true
            }
        }
        if (startup.filteredOfflineOnlineTracks) {
            persistCurrentState()
        }

        val openPlayer = PendingIntent.getActivity(
            this, 0, Intent(this, WearActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        session = MediaSession.Builder(this, player)
            .setSessionActivity(openPlayer)
            .setExtras(buildSessionExtras(sleepTimer.state.value))
            .setCallback(object : MediaSession.Callback {
                override fun onConnect(
                    session: MediaSession,
                    controller: MediaSession.ControllerInfo,
                ): MediaSession.ConnectionResult {
                    if (controller.uid == Process.myUid()) {
                        val sessionCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                            .add(SessionCommand(CMD_SET_PLAY_MODE, Bundle.EMPTY))
                            .add(SessionCommand(CMD_SET_QUALITY, Bundle.EMPTY))
                            .add(SessionCommand(CMD_SET_AUDIO_OFFLOAD, Bundle.EMPTY))
                            .add(SessionCommand(CMD_START_SLEEP_TIMER, Bundle.EMPTY))
                            .add(SessionCommand(CMD_CANCEL_SLEEP_TIMER, Bundle.EMPTY))
                            .build()
                        return MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller)
                            .setAvailableSessionCommands(sessionCommands)
                            .build()
                    }
                    if (!controller.isTrusted) return MediaSession.ConnectionResult.reject()

                    // Only the app can supply media URIs. The OS and headphones get transport controls.
                    return MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller)
                        .setAvailablePlayerCommands(
                            Player.Commands.Builder().addAll(
                                Player.COMMAND_PLAY_PAUSE,
                                Player.COMMAND_PREPARE,
                                Player.COMMAND_STOP,
                                Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
                                Player.COMMAND_SEEK_TO_DEFAULT_POSITION,
                                Player.COMMAND_SEEK_TO_PREVIOUS,
                                Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                                Player.COMMAND_SEEK_TO_NEXT,
                                Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                                Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
                                Player.COMMAND_GET_METADATA,
                                Player.COMMAND_GET_TIMELINE,
                            ).build(),
                        )
                        .build()
                }

                override fun onCustomCommand(
                    session: MediaSession,
                    controller: MediaSession.ControllerInfo,
                    customCommand: SessionCommand,
                    args: Bundle,
                ): ListenableFuture<SessionResult> {
                    if (controller.uid != Process.myUid()) {
                        return Futures.immediateFuture(SessionResult(SessionResult.RESULT_ERROR_PERMISSION_DENIED))
                    }
                    when (customCommand.customAction) {
                        CMD_SET_QUALITY -> changeQuality(args)
                        CMD_SET_PLAY_MODE -> {
                            val nextMode = parseWearPlayMode(args.getString(ARG_PLAY_MODE))
                            applyPlayMode(nextMode)
                            persistCurrentState()
                            publishSessionExtras()
                        }
                        CMD_SET_AUDIO_OFFLOAD -> {
                            val enabled = args.getBoolean(ARG_AUDIO_OFFLOAD, false)
                            if (settingsController.isAudioOffloadEnabled() != enabled) settingsController.setAudioOffload(enabled)
                            applyAudioOffload(enabled)
                            persistCurrentState()
                            publishSessionExtras()
                        }
                        CMD_START_SLEEP_TIMER -> {
                            val minutes = args.getInt(ARG_SLEEP_MINUTES, 30)
                            val finishTrack = args.getBoolean(ARG_SLEEP_FINISH_TRACK, false)
                            sleepTimer.start(minutes, finishTrack)
                            publishSessionExtras()
                        }
                        CMD_CANCEL_SLEEP_TIMER -> {
                            sleepTimer.cancel()
                            publishSessionExtras()
                        }
                    }
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
            }).build()

        serviceScope.launch {
            sleepTimer.state.collect { state ->
                session?.setSessionExtras(buildSessionExtras(state))
            }
        }
    }

    private fun changeQuality(args: Bundle) {
        val item = player.currentMediaItem ?: return
        if (item.mediaId != args.getString(ARG_MEDIA_ID) || item.onlineSong() == null || qualityChange != null) return
        val quality = args.getString(ARG_QUALITY)?.takeIf { it in wearDownloadQualityOptions } ?: return
        if (quality == (item.streamQuality ?: songQualities.resolvedQuality(item.mediaId))) {
            songQualities.save(item.mediaId, quality)
            return
        }
        val uri = args.getString(ARG_STREAM_URL)?.let(Uri::parse) ?: return
        if (uri.scheme !in setOf("http", "https") || uri.host.isNullOrBlank() ||
            songQualities.sameStream(item.mediaId, uri)
        ) return
        val position = player.currentPosition
        val replacement = item.buildUpon().setUri(uri).build().withStreamQuality(quality)
        qualityChange = QualityChange(item, quality, position)
        player.replaceCurrentStream(replacement, position)
    }

    private fun applyPlayMode(mode: WearPlayMode) {
        playMode = mode
        player.shuffleModeEnabled = (mode == WearPlayMode.Random)
        player.repeatMode = when (mode) {
            WearPlayMode.ListLoop, WearPlayMode.Random -> Player.REPEAT_MODE_ALL
            WearPlayMode.SingleLoop -> Player.REPEAT_MODE_ONE
            WearPlayMode.ListOrder, WearPlayMode.StopAfterTrack -> Player.REPEAT_MODE_OFF
        }
        player.pauseAtEndOfMediaItems = (mode == WearPlayMode.StopAfterTrack)
    }

    private fun applyAudioOffload(enabled: Boolean) {
        audioOffloadEnabled = enabled
        val effectiveOffload = enabled && !soundEffectController.settings.value.isActive
        val offloadPrefs = AudioOffloadPreferences.Builder()
            .setAudioOffloadMode(
                if (effectiveOffload) AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_ENABLED
                else AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED,
            )
            .setIsGaplessSupportRequired(false)
            .setIsSpeedChangeSupportRequired(false)
            .build()
        player.trackSelectionParameters = player.trackSelectionParameters
            .buildUpon()
            .setAudioOffloadPreferences(offloadPrefs)
            .build()
    }

    private fun publishSessionExtras() {
        session?.setSessionExtras(buildSessionExtras(sleepTimer.state.value))
    }

    private fun buildSessionExtras(timerState: SleepTimerState): Bundle = Bundle().apply {
        player.currentMediaItem?.let { item ->
            if (item.localConfiguration?.uri?.scheme == "lxqueue") {
                putString(ARG_MEDIA_ID, item.mediaId)
                putString(ARG_QUALITY, songQualities.resolvedQuality(item.mediaId))
            }
        }
        putString(EXTRA_PLAY_MODE, playMode.name)
        putBoolean(EXTRA_AUDIO_OFFLOAD, audioOffloadEnabled)
        putInt(EXTRA_SLEEP_LAST_MINUTES, sleepTimer.lastMinutes.value)
        putBoolean(EXTRA_SLEEP_FINISH_TRACK, sleepTimer.finishCurrentTrack.value)
        when (timerState) {
            SleepTimerState.Off -> putString(EXTRA_SLEEP_STATE, SLEEP_OFF)
            SleepTimerState.WaitingForTrack -> putString(EXTRA_SLEEP_STATE, SLEEP_WAITING)
            is SleepTimerState.CountingDown -> {
                putString(EXTRA_SLEEP_STATE, SLEEP_COUNTING)
                putLong(EXTRA_SLEEP_REMAINING_SEC, timerState.remainingSeconds)
            }
        }
    }

    private fun persistCurrentState() {
        val count = player.mediaItemCount
        val queue = (0 until count).mapNotNull { player.getMediaItemAt(it).toPersistedWearTrack() }
        stateStore.save(
            PersistedWearPlaybackState(
                queue = queue,
                currentIndex = player.currentMediaItemIndex.coerceAtLeast(0),
                positionMs = player.currentPosition.coerceAtLeast(0L),
                playMode = playMode.name,
                playbackSpeed = player.playbackParameters.speed.coerceIn(0.5f, 2.0f),
            ),
        )
        LxWearTileService.requestUpdate(applicationContext)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    private fun replaceArtwork(index: Int, item: MediaItem) {
        // A metadata refresh must not reset the failed-track guard on a broken playlist.
        changingArtwork = true
        try {
            player.replaceMediaItem(index, item)
        } finally {
            changingArtwork = false
        }
    }

    private fun updateSessionArtwork(item: MediaItem?, token: Long) {
        artworkJob?.cancel()
        artworkJob = serviceScope.launch {
            // Avoid mutating the playlist inside a Media3 listener callback.
            yield()
            val previous = artworkItem
            if (previous != null && previous !== item) {
                artworkItem = null
                // Keep only the current JPEG in the controller timeline.
                for (i in 0 until player.mediaItemCount) {
                    if (player.getMediaItemAt(i) !== previous) continue
                    val cleared = previous.mediaMetadata.buildUpon().setArtworkData(null, null).build()
                    replaceArtwork(i, previous.buildUpon().setMediaMetadata(cleared).build())
                    break
                }
            }
            if (item == null) return@launch
            if (item.mediaMetadata.artworkData != null) {
                // A stream replacement keeps the current cover. Clear it as usual on the next song.
                artworkItem = item
                return@launch
            }
            val song = item.onlineSong()
            val original = item.mediaMetadata.artworkUri?.toString()
            val reference = onlineCoverUrl(original) ?: onlineCoverUrl(song?.meta?.picUrl)
                ?: song?.let { userApiController.resolveArtwork(it) }
                ?: original?.takeIf(::isLocalAudioReference)
                ?: item.localConfiguration?.uri?.toString()?.takeIf(::isLocalAudioReference)
                ?: return@launch
            val bytes = try {
                loadWearArtworkJpeg(applicationContext, reference, 320)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (token != trackToken || player.currentMediaItem != item) return@launch
            if (bytes == null && reference == original) return@launch
            val metadata = item.mediaMetadata.buildUpon().setArtworkUri(Uri.parse(reference))
                .apply { if (bytes != null) setArtworkData(bytes, MediaMetadata.PICTURE_TYPE_FRONT_COVER) }
                .build()
            val meta = song?.meta as? MusicInfoMetaOnline
            val updated = item.buildUpon().setMediaMetadata(metadata).build()
                .withOnlineSong(if (meta != null) song.copy(meta = meta.copy(picUrl = reference)) else null)
            replaceArtwork(player.currentMediaItemIndex, updated)
            artworkItem = updated
        }
    }

    private fun isNetworkAvailable(): Boolean {
        return runCatching {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }.getOrDefault(false)
    }

    private fun schedulePrefetchNextOnlineTrack() {
        prefetchJob?.cancel()
        val nextIdx = player.nextMediaItemIndex
        if (nextIdx !in 0 until player.mediaItemCount) return
        val nextSong = player.getMediaItemAt(nextIdx).onlineSong() ?: return
        if (nextSong.isLocal) return
        prefetchJob = serviceScope.launch {
            streams.prefetchSong(nextSong)
        }
    }

    override fun onDestroy() {
        persistCurrentState()
        prefetchJob?.cancel()
        ongoingActivity.clear()
        sleepTimer.cancel()
        serviceScope.cancel()
        session?.release()
        session = null
        player.release()
        super.onDestroy()
    }

    companion object {
        internal const val CMD_SET_QUALITY = "cn.guoyujie666.music.wear.SET_QUALITY"
        internal const val ARG_MEDIA_ID = "media_id"
        internal const val ARG_QUALITY = "quality"
        internal const val ARG_STREAM_URL = "stream_url"
        internal const val CMD_SET_PLAY_MODE = "cn.guoyujie666.music.wear.SET_PLAY_MODE"
        internal const val CMD_SET_AUDIO_OFFLOAD = "cn.guoyujie666.music.wear.SET_AUDIO_OFFLOAD"
        internal const val CMD_START_SLEEP_TIMER = "cn.guoyujie666.music.wear.START_SLEEP_TIMER"
        internal const val CMD_CANCEL_SLEEP_TIMER = "cn.guoyujie666.music.wear.CANCEL_SLEEP_TIMER"

        internal const val ARG_PLAY_MODE = "play_mode"
        internal const val ARG_AUDIO_OFFLOAD = "audio_offload"
        internal const val ARG_SLEEP_MINUTES = "sleep_minutes"
        internal const val ARG_SLEEP_FINISH_TRACK = "sleep_finish_track"

        internal const val EXTRA_PLAY_MODE = "wear_play_mode"
        internal const val EXTRA_AUDIO_OFFLOAD = "wear_audio_offload"
        internal const val EXTRA_SLEEP_STATE = "wear_sleep_state"
        internal const val EXTRA_SLEEP_REMAINING_SEC = "wear_sleep_remaining_sec"
        internal const val EXTRA_SLEEP_LAST_MINUTES = "wear_sleep_last_minutes"
        internal const val EXTRA_SLEEP_FINISH_TRACK = "wear_sleep_finish_track"

        internal const val SLEEP_OFF = "off"
        internal const val SLEEP_COUNTING = "counting"
        internal const val SLEEP_WAITING = "waiting"
    }
}
