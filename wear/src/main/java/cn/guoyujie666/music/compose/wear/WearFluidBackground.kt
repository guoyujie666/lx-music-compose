package cn.guoyujie666.music.compose.wear

import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import cn.guoyujie666.music.compose.playerappearance.PlayerArtworkMesh
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.isActive

internal class WearFluidBackground(val palette: List<Int>, val readPhase: () -> Long)

// This effect is only composed when enabled. The two pager faces share one clock and
// the palette sampled during regular artwork preparation (including Cover Flow previews).
@Composable
internal fun rememberWearFluidBackground(
    appearance: WearPlayerAppearance,
    artworkKey: String?,
    active: Boolean,
): WearFluidBackground? {
    val incoming = appearance.artwork?.meshColors
    var palette by remember { mutableStateOf(incoming) }
    LaunchedEffect(artworkKey, incoming) {
        // Give the next cover a moment to decode: crossfade directly rather than
        // flashing the plain surface. Missing/failed artwork never sticks indefinitely.
        if (incoming == null && artworkKey != null && palette != null) delay(400)
        palette = incoming
    }
    val colors = palette ?: return null
    val varied = remember(colors) { colors.any { it != colors.first() } }
    val context = LocalContext.current.applicationContext
    val owner = LocalLifecycleOwner.current
    val reduced = wearCoverReduceMotion()
    val lowRam = remember(context) { context.getSystemService(ActivityManager::class.java)?.isLowRamDevice == true }
    val phase = remember { mutableLongStateOf(0L) }
    val run = active && varied && !reduced && !lowRam
    LaunchedEffect(owner, context, run) {
        if (!run) return@LaunchedEffect
        val scale = currentCoroutineContext()[MotionDurationScale]
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            combine(interactiveAndNotSavingPower(context), snapshotFlow { scale?.scaleFactor ?: 1f }) {
                allowed, durationScale -> if (allowed) durationScale else 0f
            }.distinctUntilChanged().collectLatest { durationScale ->
                if (durationScale <= 0f) return@collectLatest
                var previous = withFrameNanos { it }
                while (isActive) {
                    // Request a vsync only after the delay; do not wake on every
                    // display frame merely to discard it. The slow orbits need <=24 Hz.
                    delay(42L)
                    withFrameNanos { now ->
                        phase.longValue += ((now - previous).coerceIn(0, 150_000_000L) / durationScale.toDouble()).toLong()
                        previous = now
                    }
                }
            }
        }
    }
    return remember(colors, phase) { WearFluidBackground(colors) { phase.longValue } }
}

private fun interactiveAndNotSavingPower(context: Context) = callbackFlow {
    val power = context.getSystemService(PowerManager::class.java)
    fun update() { trySend(power?.let { it.isInteractive && !it.isPowerSaveMode } == true) }
    val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = update()
    }
    val filter = IntentFilter().apply {
        addAction(Intent.ACTION_SCREEN_ON)
        addAction(Intent.ACTION_SCREEN_OFF)
        addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
    }
    ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    update()
    awaitClose { context.unregisterReceiver(receiver) }
}.distinctUntilChanged()

@Composable
internal fun WearPlaybackPageBackdrop(
    appearance: WearPlayerAppearance, fluid: WearFluidBackground?, modifier: Modifier,
) {
    if (fluid != null) {
        PlayerArtworkMesh(fluid.palette, appearance.colors.background, fluid.readPhase,
            modifier.testTag("wear-player-fluid-background"), appearance.colors.onBackground, compact = true)
    } else if (LocalWearBackdrop.current == null) {
        WearPlayerBackdrop(appearance, modifier)
    }
}
