package cn.guoyujie666.music.compose.wear

import android.app.PendingIntent
import android.content.Intent
import android.os.Process
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.ui.WearUnsuitableOutputPlaybackSuppressionResolverListener

@OptIn(UnstableApi::class)
class WearPlaybackService : MediaSessionService() {
    private lateinit var player: ExoPlayer
    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val notification = DefaultMediaNotificationProvider.Builder(this)
            .setChannelId("wear_music_playback")
            .setChannelName(R.string.now_playing)
            .build()
        notification.setSmallIcon(R.drawable.ic_waveform)
        setMediaNotificationProvider(notification)

        player = ExoPlayer.Builder(this)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                /* handleAudioFocus= */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setSuppressPlaybackOnUnsuitableOutput(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
            .apply { addListener(WearUnsuitableOutputPlaybackSuppressionResolverListener(this@WearPlaybackService)) }

        val openPlayer = PendingIntent.getActivity(
            this, 0, Intent(this, WearActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        session = MediaSession.Builder(this, player)
            .setSessionActivity(openPlayer)
            .setCallback(object : MediaSession.Callback {
                override fun onConnect(
                    session: MediaSession,
                    controller: MediaSession.ControllerInfo,
                ): MediaSession.ConnectionResult {
                    if (controller.uid == Process.myUid()) return super.onConnect(session, controller)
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
            }).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onDestroy() {
        session?.release()
        session = null
        player.release()
        super.onDestroy()
    }
}
