package cn.guoyujie666.music.compose.wear

import android.content.ComponentName
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** A UI connection only. The service continues to own playback when the UI disconnects. */
internal class WearPlayerConnection(private val context: Context) {
    private val handler = Handler(Looper.getMainLooper())
    private val playback = MutableStateFlow(WearPlaybackState())
    val state = playback.asStateFlow()

    private var future: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null

    private val positionTicker = object : Runnable {
        override fun run() {
            val player = controller?.takeIf { it.isPlaying } ?: return
            playback.update { it.copy(positionMs = player.currentPosition.coerceAtLeast(0L)) }
            handler.postDelayed(this, 500L)
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = refresh()
    }

    fun connect() {
        if (future != null) return
        val token = SessionToken(context, ComponentName(context, WearPlaybackService::class.java))
        val pending = MediaController.Builder(context, token)
            .setListener(object : MediaController.Listener {
                override fun onDisconnected(controller: MediaController) {
                    if (this@WearPlayerConnection.controller !== controller) return
                    disconnect()
                    playback.update { it.copy(error = WearPlaybackError.SessionUnavailable) }
                }
            }).buildAsync()
        future = pending
        pending.addListener({
            if (future === pending) {
                try {
                    controller = pending.get().also { it.addListener(playerListener) }
                    refresh()
                } catch (error: Exception) {
                    Log.w("WearPlayer", "Playback session connection failed", error)
                    disconnect()
                    playback.update { it.copy(error = WearPlaybackError.SessionUnavailable) }
                }
            }
        }, context.mainExecutor)
    }

    fun disconnect() {
        handler.removeCallbacks(positionTicker)
        controller?.removeListener(playerListener)
        controller = null
        val pending = future
        future = null
        pending?.let(MediaController::releaseFuture)
        playback.update { it.copy(isReady = false) }
    }

    fun playItems(items: List<MediaItem>, index: Int): Boolean {
        val player = controller?.takeIf { it.isCommandAvailable(Player.COMMAND_CHANGE_MEDIA_ITEMS) } ?: return false
        if (index !in items.indices) return false
        player.setMediaItems(items, index, C.TIME_UNSET)
        player.prepare()
        player.play()
        return true
    }

    fun dispatch(action: WearPlaybackAction) {
        val player = controller ?: return
        if (player.currentMediaItem == null) return
        when (action) {
            WearPlaybackAction.TogglePlaying -> if (player.playWhenReady && player.playerError == null && player.playbackState != Player.STATE_ENDED) {
                player.pause()
            } else {
                player.prepareAndPlay()
            }
            WearPlaybackAction.Previous -> if (player.hasPreviousMediaItem()) player.seekToPreviousMediaItem() else Unit
            WearPlaybackAction.Next -> if (player.hasNextMediaItem()) player.seekToNextMediaItem() else Unit
            WearPlaybackAction.CycleRepeat -> {
                if (player.isCommandAvailable(Player.COMMAND_SET_REPEAT_MODE)) {
                    player.repeatMode = when (player.repeatMode.toWearRepeatMode().next()) {
                        WearRepeatMode.Off -> Player.REPEAT_MODE_OFF
                        WearRepeatMode.All -> Player.REPEAT_MODE_ALL
                        WearRepeatMode.One -> Player.REPEAT_MODE_ONE
                    }
                }
            }
            is WearPlaybackAction.PlayQueueItem -> if (action.index in 0 until player.mediaItemCount) {
                player.seekToDefaultPosition(action.index)
                player.prepareAndPlay()
            } else Unit
        }
    }

    private fun Player.prepareAndPlay() {
        when (playbackState) {
            Player.STATE_IDLE -> prepare()
            Player.STATE_ENDED -> seekToDefaultPosition()
        }
        play()
    }

    private fun refresh() {
        val player = controller ?: return
        val item = player.currentMediaItem
        val track = item?.toWearTrack()
        val showPause = player.playWhenReady && player.playerError == null && player.playbackState != Player.STATE_ENDED
        playback.value = WearPlaybackState(
            currentTrack = track,
            queue = List(player.mediaItemCount) { player.getMediaItemAt(it).toWearTrack() },
            currentQueueIndex = player.currentMediaItemIndex.takeIf { track != null },
            isPlaying = showPause,
            positionMs = player.currentPosition.coerceAtLeast(0L),
            durationMs = player.duration.coerceAtLeast(0L),
            canSkipPrevious = player.hasPreviousMediaItem(),
            canSkipNext = player.hasNextMediaItem(),
            isReady = true,
            currentMediaId = item?.mediaId,
            repeatMode = player.repeatMode.toWearRepeatMode(),
            error = when {
                player.playerError != null -> WearPlaybackError.ReadFailed
                player.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_UNSUITABLE_AUDIO_OUTPUT -> WearPlaybackError.ConnectAudioOutput
                else -> null
            },
        )
        handler.removeCallbacks(positionTicker)
        if (player.isPlaying) handler.postDelayed(positionTicker, 500L)
    }
}

private fun Int.toWearRepeatMode() = when (this) {
    Player.REPEAT_MODE_ALL -> WearRepeatMode.All
    Player.REPEAT_MODE_ONE -> WearRepeatMode.One
    else -> WearRepeatMode.Off
}

private fun MediaItem.toWearTrack() = WearTrack(
    title = mediaMetadata.title?.toString().orEmpty(),
    artist = mediaMetadata.artist?.toString().orEmpty(),
)
