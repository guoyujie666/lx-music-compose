@file:OptIn(com.google.android.horologist.annotations.ExperimentalHorologistApi::class)

package cn.guoyujie666.music.compose.wear

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.core.content.ContextCompat
import androidx.wear.compose.material3.MaterialTheme
import cn.guoyujie666.music.compose.wear.settings.WearPlayerCrownMode
import com.google.android.horologist.audio.ui.VolumeUiState
import com.google.android.horologist.audio.ui.material3.VolumeLevelIndicator
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

internal const val PLAYER_CROWN_SEEK_STEP_MS = 5_000L
internal fun playerCrownSeekSteps(durationMs: Long): Int =
    (durationMs.coerceAtLeast(0) / PLAYER_CROWN_SEEK_STEP_MS +
        if (durationMs % PLAYER_CROWN_SEEK_STEP_MS > 0) 1 else 0).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

internal fun playerCrownSeekPosition(step: Int, durationMs: Long): Long =
    (step.coerceAtLeast(0).toLong() * PLAYER_CROWN_SEEK_STEP_MS).coerceAtMost(durationMs.coerceAtLeast(0))

/** Installed only for the actual (settled, visible, foreground route) Now Playing page. */
@Composable
internal fun NowPlayingCrownLayer(
    active: Boolean,
    mode: WearPlayerCrownMode,
    remote: Boolean,
    remoteVolumePercent: Int,
    onSetRemoteVolume: (Int) -> Unit,
    playback: WearPlaybackState,
    onPlaybackAction: ((WearPlaybackAction) -> Unit)?,
    content: @Composable () -> Unit,
) {
    // Keep the actual media body in one stable composition slot as focus,
    // mode and navigation change. Only the modifier/side indicator change.
    val binding = when {
        !active -> CrownBinding()
        mode == WearPlayerCrownMode.AudioVolume && remote -> {
            val current = (remoteVolumePercent.coerceIn(0, 100) / 5f).roundToInt()
            volumeCrownBinding(current, 20) { onSetRemoteVolume(it * 5) }
        }
        mode == WearPlayerCrownMode.AudioVolume -> localVolumeCrownBinding()
        playback.currentTrack != null && onPlaybackAction != null && playback.durationMs > 0L &&
            playback.error == null -> key(remote, playback.seekIdentity(), playback.currentTrack.takeIf { playback.seekIdentity() == null }) {
            // Also reset the rotary adapter's fractional position and cancel an
            // uncommitted remote seek when a genuine song/queue-row change occurs.
            seekCrownBinding(playback, remote, onPlaybackAction)
        }
        else -> CrownBinding()
    }
    Box(Modifier.fillMaxSize().then(binding.modifier)) {
        content()
        val volume = binding.volume
        if (volume != null) {
            AnimatedVisibility(
                visible = binding.showIndicator,
                enter = fadeIn(tween(180)),
                exit = fadeOut(tween(180)),
                modifier = Modifier.matchParentSize().testTag("wear-nowplaying-volume-indicator"),
            ) {
                VolumeLevelIndicator(
                    volumeUiState = { volume },
                    modifier = Modifier.fillMaxSize(),
                    colorScheme = MaterialTheme.colorScheme,
                )
            }
        }
    }
}

private data class CrownBinding(
    val modifier: Modifier = Modifier,
    val volume: VolumeUiState? = null,
    val showIndicator: Boolean = false,
)

@Composable
private fun localVolumeCrownBinding(): CrownBinding {
    val context = LocalContext.current
    val audio = remember(context) { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val max = remember(audio) { audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    var step by remember(audio, max) {
        mutableIntStateOf(audio.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(0, max))
    }
    DisposableEffect(context, audio, max) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                step = audio.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(0, max)
            }
        }
        runCatching { ContextCompat.registerReceiver(
            context, receiver, IntentFilter("android.media.VOLUME_CHANGED_ACTION"), ContextCompat.RECEIVER_NOT_EXPORTED,
        ) }
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }
    return volumeCrownBinding(step, max) { next ->
        val value = next.coerceIn(0, max)
        if (value != step) {
            step = value
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, value, 0)
        }
    }
}

@Composable
private fun volumeCrownBinding(current: Int, maximum: Int, onStep: (Int) -> Unit): CrownBinding {
    var activity by remember { mutableIntStateOf(0) }
    var indicator by remember { mutableStateOf(false) }
    LaunchedEffect(activity) {
        if (activity != 0) {
            delay(1_000L)
            indicator = false
        }
    }
    return CrownBinding(
        modifier = volumeCrownModifier(
            current, maximum, onStep,
            onActivity = { indicator = true; activity++ }, tag = "wear-nowplaying-crown",
        ),
        volume = VolumeUiState(current = current, min = 0, max = maximum),
        showIndicator = indicator,
    )
}

@Composable
private fun seekCrownBinding(
    playback: WearPlaybackState,
    remote: Boolean,
    onPlaybackAction: (WearPlaybackAction) -> Unit,
) : CrownBinding {
    val max = playerCrownSeekSteps(playback.durationMs).coerceAtLeast(1)
    val observedStep = if (playback.positionMs >= playback.durationMs) max else
        (playback.positionMs.coerceAtLeast(0L) / PLAYER_CROWN_SEEK_STEP_MS).coerceAtMost(max.toLong()).toInt()
    // Retain the local target during one rotary burst so a stale 500ms/2s sample
    // does not walk a rapid dial back. Only seek, never toggle playing.
    var optimistic by remember(playback.currentMediaId, playback.durationMs) { mutableStateOf<Int?>(null) }
    val latestDispatch by rememberUpdatedState(onPlaybackAction)
    val latestDuration by rememberUpdatedState(playback.durationMs)
    LaunchedEffect(optimistic, remote) {
        val step = optimistic ?: return@LaunchedEffect
        if (remote) {
            delay(160L)
            latestDispatch(WearPlaybackAction.SeekTo(playerCrownSeekPosition(step, latestDuration)))
        }
        delay(if (remote) 1_500L else 700L)
        optimistic = null
    }
    return CrownBinding(
        modifier = volumeCrownModifier(
            optimistic ?: observedStep, max,
            onStep = { step ->
                optimistic = step
                if (!remote) latestDispatch(WearPlaybackAction.SeekTo(playerCrownSeekPosition(step, latestDuration)))
            },
            tag = "wear-nowplaying-crown",
        ),
    )
}
