package cn.guoyujie666.music.compose.core.player

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaStyleNotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import android.os.Build
import android.os.Bundle
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingSimpleBasePlayer
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.Player
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaNotification
import com.google.common.collect.ImmutableList
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import cn.guoyujie666.music.compose.R
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * Media playback service using Media3 MediaLibraryService.
 *
 * Xiaomi Super Island / system media controls require:
 * 1. A valid MediaSession with sessionActivity (launch intent)
 * 2. All standard player commands exposed (SEEK_TO_NEXT, SEEK_TO_PREVIOUS, PLAY_PAUSE, etc.)
 * 3. Media3's DefaultMediaNotificationProvider handles normal playback; the initial URL
 *    preparation uses a temporary notification until the first real item is available.
 * 4. Proper audio focus attributes set on the player
 * 5. MediaStyle notification on the correct channel
 */
@androidx.annotation.OptIn(UnstableApi::class)
@AndroidEntryPoint
class MusicPlaybackService : MediaLibraryService() {

    @Inject lateinit var exoPlayerManager: ExoPlayerManager
    @Inject lateinit var playerController: PlayerController

    private var mediaLibrarySession: MediaLibrarySession? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var preparingNotification = false

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        configureNotificationProvider()

        // Set audio attributes for media playback (required for proper audio focus)
        exoPlayerManager.exoPlayer.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build(),
            /* handleAudioFocus= */ true
        )

        // Keep queue commands and their listener updates consistent even though
        // ExoPlayer holds only one real item. All user actions share controller state.
        val wrappedPlayer = object : ForwardingSimpleBasePlayer(exoPlayerManager.exoPlayer) {
            fun preparationChanged() = invalidateState()

            override fun getState(): SimpleBasePlayer.State {
                val state = super.getState()
                val builder = state.buildUpon()
                    .setAvailableCommands(state.availableCommands.buildUpon().addAll(
                        Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                        Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM
                    ).build())
                // The controller has retained the old timeline while resolving the
                // next URL. ExoPlayer is idle/ended, but logical playback is buffering.
                // Media3 otherwise demotes its service between every pair of tracks.
                if (projectPreparingBuffering(exoPlayerManager.preparingPlayback.value, !state.timeline.isEmpty, state.playbackState)) {
                    builder.setPlayerError(null)
                        .setPlaybackState(Player.STATE_BUFFERING)
                        .setPlayWhenReady(true, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
                }
                return builder.build()
            }

            override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
                when (seekCommand) {
                    Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM ->
                        playerController.playNext(isAuto = false)
                    Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM ->
                        playerController.playPrev(isAuto = false)
                    else -> playerController.seekTo(if (positionMs == C.TIME_UNSET) 0L else positionMs)
                }
                return Futures.immediateVoidFuture()
            }

            override fun handlePrepare(): ListenableFuture<*> {
                // MediaSession sends prepare() before play() for an idle player.
                // During a switch the retained item belongs to the invalidated request.
                if (exoPlayerManager.currentRequestId == null) return Futures.immediateVoidFuture()
                return super.handlePrepare()
            }

            override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
                if (playWhenReady) playerController.play() else playerController.pause()
                return Futures.immediateVoidFuture()
            }

            override fun handleStop(): ListenableFuture<*> {
                playerController.stop()
                return Futures.immediateVoidFuture()
            }
        }

        // Build sessionActivity — the PendingIntent launched when the user taps
        // the media notification or Xiaomi Super Island / system media widget.
        val sessionActivity = PendingIntent.getActivity(
            this,
            0,
            packageManager.getLaunchIntentForPackage(packageName)?.apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            } ?: Intent(),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        mediaLibrarySession = MediaLibrarySession.Builder(this, wrappedPlayer, MyCallback())
            .setSessionActivity(sessionActivity)
            .build()
        serviceScope.launch {
            exoPlayerManager.preparingPlayback.collect {
                wrappedPlayer.preparationChanged()
                // The notification manager's controller receives the projected
                // state asynchronously. Update even when the playlist is empty.
                triggerNotificationUpdate()
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_PAUSE_PREPARATION) {
            playerController.pause()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_PREPARE_PLAYBACK) {
            // startForegroundService() is invoked while the user is still in the app.
            // On the first song there isn't a real MediaItem until its URL resolves,
            // so DefaultMediaNotificationProvider cannot satisfy the FGS deadline.
            val session = mediaLibrarySession
            if (session != null) {
                try {
                    showPreparingForeground(session)
                    addSession(session)
                    if (!exoPlayerManager.preparingPlayback.value && !session.player.playWhenReady) {
                        // Preparation was cancelled before Android delivered the start
                        // intent. Satisfy its deadline but don't leave an idle FGS.
                        preparingNotification = false
                        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    }
                } catch (e: IllegalStateException) {
                    Log.w(TAG, "Unable to enter playback foreground", e)
                    stopSelf(startId)
                    return START_NOT_STICKY
                }
            }
        }
        return super.onStartCommand(intent, flags, startId)
    }

    override fun onUpdateNotificationAsync(
        session: MediaSession,
        startInForegroundRequired: Boolean,
    ): ListenableFuture<Void?> {
        val player = session.player
        val preparing = exoPlayerManager.preparingPlayback.value
        // Never let a stale/empty notification controller remove the temporary
        // foreground notification. Once it observes the real buffering item,
        // Media3 takes ownership of the same notification ID again.
        when (preparationNotificationAction(
            preparing = preparing,
            timelineHasItem = !player.currentTimeline.isEmpty,
            foregroundRequired = startInForegroundRequired,
            temporaryForeground = preparingNotification,
            playWhenReady = player.playWhenReady,
            playbackState = player.playbackState,
        )) {
            PreparationNotificationAction.SHOW -> return try {
                showPreparingForeground(session)
                Futures.immediateVoidFuture()
            } catch (e: IllegalStateException) {
                Futures.immediateFailedFuture(e)
            }
            PreparationNotificationAction.KEEP -> return Futures.immediateVoidFuture()
            PreparationNotificationAction.DELEGATE -> Unit
        }
        preparingNotification = false
        return super.onUpdateNotificationAsync(session, startInForegroundRequired)
    }

    private fun showPreparingForeground(session: MediaSession) {
        // Reassert foreground even if the temporary flag is already set. A
        // previously queued Media3 notification callback may have demoted it.
        val track = playerController.currentMusicInfo.value?.musicInfo
        val pause = PendingIntent.getService(
            this, 1, Intent(this, MusicPlaybackService::class.java).setAction(ACTION_PAUSE_PREPARATION),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(track?.name ?: getString(R.string.app_name))
            .setContentText(getString(R.string.playback_preparing))
            .setContentIntent(session.sessionActivity)
            .setStyle(MediaStyleNotificationHelper.MediaStyle(session).setShowActionsInCompactView(0))
            .addAction(android.R.drawable.ic_media_pause, getString(R.string.playback_pause), pause)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .build()
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        preparingNotification = true
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? =
        mediaLibrarySession

    override fun onTaskRemoved(rootIntent: Intent?) {
        playerController.destroy()
        exoPlayerManager.stopPlaybackService()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        mediaLibrarySession?.run {
            // Do NOT release the ExoPlayer here — it's a shared singleton managed by ExoPlayerManager.
            // Only release the session binding.
            release()
        }
        mediaLibrarySession = null
        serviceScope.cancel()
        exoPlayerManager.onPlaybackServiceDestroyed()
        super.onDestroy()
    }

    /**
     * Configure the notification channel for media playback.
     * IMPORTANCE_LOW avoids sound/vibration but still shows in the shade.
     * Media3's DefaultMediaNotificationProvider uses this channel.
     */
    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, "音乐播放", NotificationManager.IMPORTANCE_LOW)
                        .apply {
                            description = "音乐播放控制"
                            setShowBadge(false)
                        }
                )
            }
        }
    }

    /**
     * Configure Media3's DefaultMediaNotificationProvider to use our channel
     * and show proper media controls. This replaces the manual notification
     * and is what Xiaomi Super Island / system media controls read from.
     */
    private fun configureNotificationProvider() {
        val provider = DefaultMediaNotificationProvider.Builder(this)
            .setChannelId(CHANNEL_ID)
            .setChannelName(R.string.app_name)
            .setNotificationId(NOTIFICATION_ID)
            .build()
        provider.setSmallIcon(R.mipmap.ic_launcher)
        setMediaNotificationProvider(object : MediaNotification.Provider by provider {
            override fun createNotification(
                mediaSession: MediaSession,
                mediaButtonPreferences: ImmutableList<CommandButton>,
                actionFactory: MediaNotification.ActionFactory,
                onNotificationChangedCallback: MediaNotification.Provider.Callback,
            ): MediaNotification = provider.createNotification(
                mediaSession, mediaButtonPreferences, actionFactory,
                // A late album-art callback on the old notification must not
                // replace/demote our temporary preparation notification.
                MediaNotification.Provider.Callback { notification ->
                    if (!preparingNotification) onNotificationChangedCallback.onNotificationChanged(notification)
                },
            )
        })
    }

    /**
     * MediaLibrarySession.Callback — grants full player and session commands
     * to all controllers (system UI, Xiaomi Super Island, Bluetooth, etc.)
     */
    private inner class MyCallback : MediaLibrarySession.Callback {
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo
        ): MediaSession.ConnectionResult {
            // Grant all standard player commands so system UI can show
            // play/pause, next, previous, seek bar, etc.
            val playerCommands = Player.Commands.Builder()
                .addAllCommands()
                .build()

            val sessionCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                .add(SessionCommand("NEXT", Bundle.EMPTY))
                .add(SessionCommand("PREV", Bundle.EMPTY))
                .build()

            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailablePlayerCommands(playerCommands)
                .setAvailableSessionCommands(sessionCommands)
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle
        ): ListenableFuture<SessionResult> {
            when (customCommand.customAction) {
                "NEXT" -> playerController.playNext(isAuto = false)
                "PREV" -> playerController.playPrev(isAuto = false)
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }
    }

    companion object {
        private const val TAG = "MusicPlaybackService"
        private const val ACTION_PREPARE_PLAYBACK = "cn.guoyujie666.music.compose.PREPARE_PLAYBACK"
        private const val ACTION_PAUSE_PREPARATION = "cn.guoyujie666.music.compose.PAUSE_PREPARATION"
        const val CHANNEL_ID = "lx_music_playback"
        const val NOTIFICATION_ID = 1
    }
}
