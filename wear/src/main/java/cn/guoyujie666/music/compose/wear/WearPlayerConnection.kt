package cn.guoyujie666.music.compose.wear

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import cn.guoyujie666.music.compose.core.player.SleepTimerState
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** A UI connection only. The service continues to own playback when the UI disconnects. */
internal class WearPlayerConnection(private val context: Context) {
    private val handler = Handler(Looper.getMainLooper())
    private val playback = MutableStateFlow(WearPlaybackState())
    val state = playback.asStateFlow()
    private val _positionMs = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    private var future: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private var sessionExtras: Bundle = Bundle.EMPTY

    // Read only on the main thread while the lyrics page is visible.
    fun currentPositionMs(): Long? = controller?.takeIf {
        it.isConnected && it.isCommandAvailable(Player.COMMAND_GET_CURRENT_MEDIA_ITEM) && it.currentMediaItem != null
    }?.currentPosition?.coerceAtLeast(0L)

    private val positionTicker = object : Runnable {
        override fun run() {
            val player = controller?.takeIf { it.isPlaying } ?: return
            if (refreshIfTrackChanged(player)) return
            // Update only the lightweight position flow so playing does not force
            // a root-level WearMusicApp / HorizontalPager recomposition every 500ms.
            _positionMs.value = player.currentPosition.coerceAtLeast(0L)
            handler.postDelayed(this, 500L)
        }
    }

    private var seekRevision = 0L
    private val playerListener = object : Player.Listener {
        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            if (reason == Player.DISCONTINUITY_REASON_SEEK || reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT) {
                seekRevision++
            }
        }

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

                override fun onExtrasChanged(controller: MediaController, extras: Bundle) {
                    if (this@WearPlayerConnection.controller !== controller) return
                    sessionExtras = extras
                    refresh()
                }
            }).buildAsync()
        future = pending
        pending.addListener({
            if (future === pending) {
                try {
                    val connected = pending.get()
                    controller = connected.also { it.addListener(playerListener) }
                    sessionExtras = connected.sessionExtras
                    refresh()
                } catch (error: Exception) {
                    Log.w("WearPlayer", "Playback session connection failed", error)
                    disconnect()
                    playback.update { it.copy(error = WearPlaybackError.SessionUnavailable) }
                }
            }
        }, ContextCompat.getMainExecutor(context))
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

    fun playItems(items: List<MediaItem>, index: Int, shuffle: Boolean = false): Boolean {
        val player = controller?.takeIf { it.isCommandAvailable(Player.COMMAND_CHANGE_MEDIA_ITEMS) } ?: return false
        if (index !in items.indices) return false
        val targetItems = items.map { it.forWatchNetwork() }
        val currentIds = List(player.mediaItemCount) { i -> player.getMediaItemAt(i).mediaId }
        val targetIds = targetItems.map { it.mediaId }
        if (isSameQueueAndTrack(currentIds, player.currentMediaItemIndex, targetIds, index, shuffle)) {
            player.prepareAndPlay()
            return true
        }
        val targetId = targetIds[index]
        val isSameActiveTrack = !shuffle &&
            targetId.isNotEmpty() &&
            targetId == player.currentMediaItem?.mediaId &&
            player.playbackState != Player.STATE_ENDED
        val startPositionMs = if (isSameActiveTrack) player.currentPosition.coerceAtLeast(0L) else C.TIME_UNSET
        if (shuffle) {
            sendPlayMode(WearPlayMode.Random)
        }
        player.setMediaItems(targetItems, index, startPositionMs)
        player.prepare()
        player.play()
        refreshIfTrackChanged(player)
        return true
    }

    fun addPlayNext(item: MediaItem): Boolean {
        val player = controller?.takeIf { it.isCommandAvailable(Player.COMMAND_CHANGE_MEDIA_ITEMS) } ?: return false
        if (player.mediaItemCount == 0) {
            player.setMediaItems(listOf(item.forWatchNetwork()), 0, C.TIME_UNSET)
            player.prepare()
            player.play()
        } else {
            val insertIndex = (player.currentMediaItemIndex + 1).coerceIn(0, player.mediaItemCount)
            player.addMediaItem(insertIndex, item.forWatchNetwork())
        }
        refresh()
        return true
    }

    fun selectQuality(mediaId: String, quality: String, url: String?): Boolean {
        val player = controller?.takeIf { it.isConnected && it.currentMediaItem?.mediaId == mediaId } ?: return false
        val command = SessionCommand(WearPlaybackService.CMD_SET_QUALITY, Bundle.EMPTY)
        if (!player.availableSessionCommands.contains(command)) return false
        player.sendCustomCommand(command, Bundle().apply {
            putString(WearPlaybackService.ARG_MEDIA_ID, mediaId)
            putString(WearPlaybackService.ARG_QUALITY, quality)
            putString(WearPlaybackService.ARG_STREAM_URL, url)
        })
        return true
    }

    fun dispatch(action: WearPlaybackAction) {
        val player = controller ?: return
        when (action) {
            is WearPlaybackAction.StartSleepTimer -> {
                player.sendCustomCommand(
                    SessionCommand(WearPlaybackService.CMD_START_SLEEP_TIMER, Bundle.EMPTY),
                    Bundle().apply {
                        putInt(WearPlaybackService.ARG_SLEEP_MINUTES, action.minutes)
                        putBoolean(WearPlaybackService.ARG_SLEEP_FINISH_TRACK, action.finishCurrentTrack)
                    },
                )
                return
            }
            WearPlaybackAction.CancelSleepTimer -> {
                player.sendCustomCommand(
                    SessionCommand(WearPlaybackService.CMD_CANCEL_SLEEP_TIMER, Bundle.EMPTY),
                    Bundle.EMPTY,
                )
                return
            }
            is WearPlaybackAction.SetAudioOffload -> {
                player.sendCustomCommand(
                    SessionCommand(WearPlaybackService.CMD_SET_AUDIO_OFFLOAD, Bundle.EMPTY),
                    Bundle().apply { putBoolean(WearPlaybackService.ARG_AUDIO_OFFLOAD, action.enabled) },
                )
                return
            }
            WearPlaybackAction.CyclePlayMode -> {
                sendPlayMode(playback.value.playMode.next())
                return
            }
            is WearPlaybackAction.SetPlayMode -> {
                sendPlayMode(action.mode)
                return
            }
            is WearPlaybackAction.SetSpeed -> {
                player.setPlaybackSpeed(action.speed.coerceIn(0.5f, 2.0f))
                refresh()
                return
            }
            is WearPlaybackAction.RemoveQueueItem -> {
                if (action.index in 0 until player.mediaItemCount &&
                    player.isCommandAvailable(Player.COMMAND_CHANGE_MEDIA_ITEMS)
                ) {
                    player.removeMediaItem(action.index)
                    refresh()
                }
                return
            }
            else -> Unit
        }
        if (player.currentMediaItem == null) return
        when (action) {
            WearPlaybackAction.TogglePlaying -> if (player.playWhenReady && player.playerError == null && player.playbackState != Player.STATE_ENDED) {
                player.pause()
            } else {
                player.prepareAndPlay()
            }
            WearPlaybackAction.Previous -> if (player.hasPreviousMediaItem()) player.seekToPreviousMediaItem() else Unit
            WearPlaybackAction.Next -> if (player.hasNextMediaItem()) player.seekToNextMediaItem() else Unit
            is WearPlaybackAction.SeekTo -> {
                val maxDuration = player.duration.coerceAtLeast(0L)
                val target = if (maxDuration > 0L) action.positionMs.coerceIn(0L, maxDuration) else action.positionMs.coerceAtLeast(0L)
                player.seekTo(target)
                refresh()
            }
            is WearPlaybackAction.SeekBy -> {
                val maxDuration = player.duration.coerceAtLeast(0L)
                val raw = (player.currentPosition + action.deltaMs).coerceAtLeast(0L)
                val target = if (maxDuration > 0L) raw.coerceAtMost(maxDuration) else raw
                player.seekTo(target)
                refresh()
            }
            is WearPlaybackAction.PlayQueueItem -> if (action.index in 0 until player.mediaItemCount) {
                if (!shouldPreserveCurrentPositionOnQueueSelect(action.index, player.currentMediaItemIndex, player.playbackState)) {
                    player.seekToDefaultPosition(action.index)
                }
                player.prepareAndPlay()
            } else Unit
            else -> Unit
        }
        refreshIfTrackChanged(player)
    }

    // A position update must not advance the previous song while Media3 events are in flight.
    private fun refreshIfTrackChanged(player: Player): Boolean {
        val state = playback.value
        val item = player.currentMediaItem
        if (item?.mediaId == state.currentMediaId &&
            (item == null || player.currentMediaItemIndex == state.currentQueueIndex)
        ) return false
        refresh()
        return true
    }

    private fun sendPlayMode(mode: WearPlayMode) {
        val player = controller ?: return
        player.sendCustomCommand(
            SessionCommand(WearPlaybackService.CMD_SET_PLAY_MODE, Bundle.EMPTY),
            Bundle().apply { putString(WearPlaybackService.ARG_PLAY_MODE, mode.name) },
        )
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
        val buffering = player.playWhenReady && player.playbackState == Player.STATE_BUFFERING
        val extras = sessionExtras
        val mode = extras.getString(WearPlaybackService.EXTRA_PLAY_MODE)?.let(::parseWearPlayMode)
            ?: inferPlayMode(player)
        val audioOffload = extras.getBoolean(WearPlaybackService.EXTRA_AUDIO_OFFLOAD, false)
        val sleepState = when (extras.getString(WearPlaybackService.EXTRA_SLEEP_STATE)) {
            WearPlaybackService.SLEEP_COUNTING -> SleepTimerState.CountingDown(
                extras.getLong(WearPlaybackService.EXTRA_SLEEP_REMAINING_SEC, 0L),
            )
            WearPlaybackService.SLEEP_WAITING -> SleepTimerState.WaitingForTrack
            else -> SleepTimerState.Off
        }
        val sleepMinutes = extras.getInt(WearPlaybackService.EXTRA_SLEEP_LAST_MINUTES, 30).coerceIn(1, 240)
        val sleepFinish = extras.getBoolean(WearPlaybackService.EXTRA_SLEEP_FINISH_TRACK, false)

        val currentPos = player.currentPosition.coerceAtLeast(0L)
        _positionMs.value = currentPos
        playback.value = WearPlaybackState(
            currentTrack = track,
            currentOnlineSong = item?.onlineSong(),
            currentQuality = item?.streamQuality ?: extras.getString(WearPlaybackService.ARG_QUALITY)
                ?.takeIf { extras.getString(WearPlaybackService.ARG_MEDIA_ID) == item?.mediaId },
            queue = List(player.mediaItemCount) { player.getMediaItemAt(it).toWearTrack() },
            currentQueueIndex = player.currentMediaItemIndex.takeIf { track != null },
            isPlaying = player.isPlaying,
            isBuffering = buffering,
            playbackErrorCode = player.playerError?.errorCode,
            positionMs = currentPos,
            seekRevision = seekRevision,
            durationMs = player.duration.coerceAtLeast(0L),
            canSkipPrevious = player.hasPreviousMediaItem(),
            canSkipNext = player.hasNextMediaItem(),
            isReady = true,
            currentMediaId = item?.mediaId,
            playMode = mode,
            playbackSpeed = player.playbackParameters.speed.coerceIn(0.5f, 2.0f),
            audioOffloadEnabled = audioOffload,
            sleepTimer = sleepState,
            sleepTimerDefaultMinutes = sleepMinutes,
            sleepTimerFinishTrack = sleepFinish,
            error = if (player.playerError != null) WearPlaybackError.ReadFailed else null,
        )
        handler.removeCallbacks(positionTicker)
        if (player.isPlaying) handler.postDelayed(positionTicker, 500L)
    }

    private fun inferPlayMode(player: Player): WearPlayMode = when {
        player.shuffleModeEnabled -> WearPlayMode.Random
        player.repeatMode == Player.REPEAT_MODE_ONE -> WearPlayMode.SingleLoop
        player.repeatMode == Player.REPEAT_MODE_ALL -> WearPlayMode.ListLoop
        else -> WearPlayMode.ListOrder
    }
}

private fun MediaItem.toWearTrack() = WearTrack(
    title = mediaMetadata.title?.toString().orEmpty(),
    artist = mediaMetadata.artist?.toString().orEmpty(),
    artworkUri = mediaMetadata.artworkUri?.toString()?.takeIf(String::isNotBlank)
        ?: localConfiguration?.uri?.toString()?.takeIf(::isLocalAudioReference)
        ?: mediaId.takeIf(::isLocalAudioReference),
    mediaId = mediaId.takeIf { it.isNotBlank() },
)

internal fun shouldPreserveCurrentPositionOnQueueSelect(
    selectedIndex: Int,
    currentIndex: Int,
    playbackState: Int,
): Boolean = selectedIndex == currentIndex && playbackState != Player.STATE_ENDED

internal fun isSameQueueAndTrack(
    currentMediaIds: List<String>,
    currentIndex: Int,
    targetMediaIds: List<String>,
    targetIndex: Int,
    shuffle: Boolean,
): Boolean = !shuffle &&
    currentIndex == targetIndex &&
    targetIndex in targetMediaIds.indices &&
    currentMediaIds == targetMediaIds
