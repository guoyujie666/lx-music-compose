package cn.guoyujie666.music.compose.core.player.superlyric

import androidx.annotation.RequiresApi
import androidx.media3.common.Player
import cn.guoyujie666.music.compose.core.player.ExoPlayerManager
import cn.guoyujie666.music.compose.core.player.PlaybackLyricDocument
import cn.guoyujie666.music.compose.core.player.PlayerController
import cn.guoyujie666.music.compose.core.setting.SettingsManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.io.Closeable
import java.util.concurrent.atomic.AtomicLong

/**
 * Phone MediaLibraryService binding. API 24/25 never create this object.
 * All sessions share one worker, so an old asynchronous clear can't race a new service's publish.
 */
@RequiresApi(26)
internal object SuperLyricBinding {
    private val bindings by lazy {
        SuperLyricSessionBindings(
            SuperLyricPublicationQueue(
                CoroutineScope(SupervisorJob() + Dispatchers.IO),
                OfficialSuperLyricTransport,
            )
        )
    }

    fun bind(
        scope: CoroutineScope,
        player: Player,
        manager: ExoPlayerManager,
        controller: PlayerController,
        settings: SettingsManager,
    ): Closeable = bindings.bind(
        scope, player, { manager.currentRequestId }, controller.playbackLyricDocument,
        settings.settingsFlow.map {
            it.isShowSuperLyric && !it.isShowBluetoothLyric
        }.distinctUntilChanged()
    )
}

internal class SuperLyricSessionBindings(private val queue: SuperLyricPublicationQueue) {
    private val tokens = AtomicLong()
    // Binding and close calls are on the MediaSession/application main looper.
    private var activeToken = 0L

    fun bind(
        scope: CoroutineScope,
        player: Player,
        currentRequestId: () -> Long?,
        documents: Flow<PlaybackLyricDocument?>,
        enabled: Flow<Boolean>,
    ): Closeable {
        val token = tokens.incrementAndGet()
        activeToken = token
        // A new instance replaces the previous binding even if disabled.
        // This also covers overlapping Service destruction/recreation.
        queue.submit(null)
        val tracks = MutableStateFlow(snapshot(player, currentRequestId()))
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                tracks.value = snapshot(player, currentRequestId())
            }
        }
        player.addListener(listener)
        var previous: SuperLyricPublication? = null
        val job = scope.launch {
            combine(enabled, documents, tracks) { on, doc, track ->
                selectSuperLyricPublication(token, on, doc, track, previous)
            }.collect { next ->
                if (activeToken != token || next == previous) return@collect
                previous = next
                queue.submit(next)
            }
        }
        return Closeable {
            player.removeListener(listener)
            job.cancel()
            if (activeToken == token) {
                activeToken = 0L
                // Even if onDestroy cancels the service scope, the serial IO
                // worker owns any in-flight publish and follows it with clear.
                if (previous != null) queue.submit(null)
            }
        }
    }

    private fun snapshot(player: Player, requestId: Long?): SuperLyricSessionTrack? {
        requestId ?: return null
        val mediaId = player.currentMediaItem?.mediaId ?: return null
        if (!mediaId.startsWith("request:$requestId:") ||
            (player.playbackState != Player.STATE_READY && player.playbackState != Player.STATE_BUFFERING)
        ) return null
        val title = player.mediaMetadata.title?.toString() ?: return null
        return SuperLyricSessionTrack(
            requestId = requestId,
            mediaId = mediaId,
            title = title,
            durationMs = player.duration.coerceAtLeast(0L),
            ready = player.playbackState == Player.STATE_READY,
        )
    }
}
