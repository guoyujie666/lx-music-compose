@file:OptIn(com.google.android.horologist.annotations.ExperimentalHorologistApi::class)

package cn.guoyujie666.music.compose.wear

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Comment
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.rotary.onPreRotaryScrollEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.foundation.rotary.RotaryScrollableDefaults
import androidx.wear.compose.foundation.rotary.RotarySnapLayoutInfoProvider
import androidx.wear.compose.foundation.rotary.rotaryScrollable
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.FilledTonalIconButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ListHeaderDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import cn.guoyujie666.music.compose.wear.download.qualityLabelRes
import com.google.android.horologist.audio.OutputSwitcher
import com.google.android.horologist.audio.ui.VolumeUiState
import com.google.android.horologist.audio.ui.material3.VolumeScreen as HorologistVolumeScreen
import kotlin.math.roundToInt

@Composable
internal fun PlayerOptionsScreen(
    playback: WearPlaybackState,
    onPlaybackAction: ((WearPlaybackAction) -> Unit)?,
    isCurrentLoved: Boolean = false,
    onToggleLoveCurrent: () -> Unit = {},
    onAddCurrentToPlaylist: () -> Unit = {},
    onOpenCurrentDetail: () -> Unit = {},
    onOpenComments: () -> Unit = {},
    onOpenSourceSwitch: () -> Unit = {},
    onOpenQuality: (() -> Unit)? = null,
) {
    val state = rememberTransformingLazyColumnState()
    val spec = rememberTransformationSpec()

    ScreenScaffold(
        scrollState = state,
        scrollIndicator = { CaptureAwareScrollIndicator(state) },
    ) { padding ->
        TransformingLazyColumn(
            state = state,
            contentPadding = padding,
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            item {
                ListHeader(
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ListHeaderDefaults.minimumTopListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                ) { Text(stringResource(R.string.more_options)) }
            }
            if (playback.currentTrack != null) {
                item {
                    FilledTonalButton(
                        onClick = onToggleLoveCurrent,
                        modifier = Modifier.fillMaxWidth()
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                            .transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                        colors = if (isCurrentLoved) {
                            ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.primary,
                                iconColor = MaterialTheme.colorScheme.primary,
                            )
                        } else {
                            ButtonDefaults.filledTonalButtonColors()
                        },
                        icon = {
                            Icon(
                                imageVector = if (isCurrentLoved) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                contentDescription = null,
                            )
                        },
                        label = {
                            Text(
                                stringResource(if (isCurrentLoved) R.string.song_unlike else R.string.song_like),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                }
                item {
                    FilledTonalButton(
                        onClick = onAddCurrentToPlaylist,
                        modifier = Modifier.fillMaxWidth()
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                            .transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                        icon = { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = null) },
                        label = { Text(stringResource(R.string.song_add_to_playlist), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                }
                item {
                    FilledTonalButton(
                        onClick = onOpenComments,
                        modifier = Modifier.fillMaxWidth()
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                            .transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                        icon = { Icon(Icons.AutoMirrored.Rounded.Comment, contentDescription = null) },
                        label = { Text(stringResource(R.string.comments_title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                }
                if (onOpenQuality != null) {
                    item {
                        FilledTonalButton(
                            onClick = onOpenQuality,
                            modifier = Modifier.fillMaxWidth()
                                .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                                .transformedHeight(this, spec),
                            transformation = SurfaceTransformation(spec),
                            icon = { Icon(Icons.Rounded.HighQuality, contentDescription = null) },
                            label = { Text(stringResource(R.string.switch_quality)) },
                            secondaryLabel = {
                                Text(stringResource(playback.currentQuality?.let(::qualityLabelRes) ?: R.string.quality_unknown))
                            },
                        )
                    }
                }
                item {
                    FilledTonalButton(
                        onClick = onOpenSourceSwitch,
                        modifier = Modifier.fillMaxWidth()
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                            .transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                        icon = { Icon(Icons.Rounded.SwapHoriz, contentDescription = null) },
                        label = { Text(stringResource(R.string.source_switch_title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                }
            }
            item {
                FilledTonalButton(
                    onClick = { onPlaybackAction?.invoke(WearPlaybackAction.CyclePlayMode) },
                    enabled = onPlaybackAction != null,
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    icon = { Icon(playModeIcon(playback.playMode), contentDescription = null) },
                    label = { Text(stringResource(R.string.play_mode_label), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    secondaryLabel = { Text(stringResource(playModeLabelRes(playback.playMode)), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
            if (playback.currentTrack != null) {
                item {
                    FilledTonalButton(
                        onClick = onOpenCurrentDetail,
                        modifier = Modifier.fillMaxWidth()
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                            .transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                        icon = { Icon(Icons.Rounded.Info, contentDescription = null) },
                        label = { Text(stringResource(R.string.song_detail_title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                }
            }
        }
    }
}

/** Virtual equal-size items for the native Wear rotary snap and haptic implementation. */
internal class VolumeCrownPosition(val maximum: Int, val stride: Float, initial: Int) : RotarySnapLayoutInfoProvider {
    private var position by mutableFloatStateOf(initial.coerceIn(0, maximum) * stride)
    override val averageItemSize get() = stride
    override val currentItemIndex get() = (position / stride).roundToInt().coerceIn(0, maximum)
    override val currentItemOffset get() = position - currentItemIndex * stride
    override val totalItemCount get() = maximum + 1
    val canScrollForward get() = position < maximum * stride - .01f
    val canScrollBackward get() = position > .01f

    // Synchronize a touch/key/external change, but do not discard sub-detent rotary progress
    // when our own rounded value has just been echoed by the screen.
    fun synchronize(step: Int) {
        if (currentItemIndex != step.coerceIn(0, maximum)) position = step.coerceIn(0, maximum) * stride
    }

    fun consume(delta: Float, onStep: (Int) -> Unit): Float {
        if (!delta.isFinite()) return 0f
        val previous = position
        val before = currentItemIndex
        position = (position + delta).coerceIn(0f, maximum * stride)
        if (currentItemIndex != before) onStep(currentItemIndex)
        return position - previous
    }
}

@Composable
internal fun volumeCrownModifier(
    current: Int, maximum: Int, onStep: (Int) -> Unit,
    onActivity: (() -> Unit)? = null, tag: String = "wear-volume-crown",
): Modifier {
    // 1 logical item = 1 system volume step, not one raw rotary callback.
    val stride = with(LocalDensity.current) { 56.dp.toPx() }
    val position = remember(maximum, stride) { VolumeCrownPosition(maximum, stride, current) }
    val latestOnStep by rememberUpdatedState(onStep)
    val latestActivity by rememberUpdatedState(onActivity)
    val scrollable = remember(position) {
        val delegate = ScrollableState { position.consume(it, latestOnStep) }
        object : ScrollableState by delegate {
            // Actual limits allow the official rotary API to emit native edge feedback.
            override val canScrollForward get() = position.canScrollForward
            override val canScrollBackward get() = position.canScrollBackward
        }
    }
    val rotary = RotaryScrollableDefaults.snapBehavior(scrollable, position, hapticFeedbackEnabled = true)
    val focus = remember { FocusRequester() }
    LaunchedEffect(current, position) { position.synchronize(current) }
    LaunchedEffect(focus) { focus.requestFocus() }
    return Modifier.onPreRotaryScrollEvent { event ->
        if (event.verticalScrollPixels.isFinite() && event.verticalScrollPixels != 0f) latestActivity?.invoke()
        false
    }.rotaryScrollable(rotary, focus).testTag(tag)
}

@Composable
internal fun PlayerVolumeScreen() {
    val context = LocalContext.current
    val audioManager = remember(context) { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val maxVolume = remember(audioManager) { audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    var currentVolume by remember(audioManager) {
        mutableIntStateOf(audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(0, maxVolume))
    }

    DisposableEffect(context, audioManager, maxVolume) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                currentVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(0, maxVolume)
            }
        }
        val filter = IntentFilter("android.media.VOLUME_CHANGED_ACTION")
        runCatching {
            ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        }
        onDispose {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    fun applyVolume(next: Int) {
        val clamped = next.coerceIn(0, maxVolume)
        if (clamped != currentVolume) {
            currentVolume = clamped
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, clamped, 0)
        }
    }

    MediaVolumeControls(
        current = currentVolume,
        maximum = maxVolume,
        percent = ((currentVolume.toFloat() / maxVolume) * 100f).roundToInt(),
        title = stringResource(R.string.volume),
        onStep = ::applyVolume,
        onOutput = { launchAudioOutput(context) },
    )
}

@Composable
internal fun RemotePhoneVolumeScreen(
    volumePercent: Int,
    onSetVolumePercent: (Int) -> Unit,
) {
    var localPercent by remember(volumePercent) { mutableIntStateOf(volumePercent.coerceIn(0, 100)) }
    // Clamp/round arbitrary phone volume to the closest 5% rotary/slider detent.
    val remoteStep = (localPercent / 5f).roundToInt().coerceIn(0, 20)

    fun applyPercent(next: Int) {
        val clamped = next.coerceIn(0, 100)
        if (clamped != localPercent) {
            localPercent = clamped
            onSetVolumePercent(clamped)
        }
    }

    MediaVolumeControls(
        current = remoteStep,
        maximum = 20,
        percent = localPercent,
        title = stringResource(R.string.mode_phone_remote),
        onStep = { applyPercent(it * 5) },
    )
}

private fun launchAudioOutput(context: Context) {
    val switched = runCatching {
        with(OutputSwitcher) { context.launchSystemMediaOutputSwitcherUi() }
    }.getOrDefault(false)
    if (switched) return
    // Only opens the system's device settings; the user controls pairing/connection.
    runCatching { context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
        .onFailure { Toast.makeText(context, R.string.volume_output_unavailable, Toast.LENGTH_SHORT).show() }
}

@Composable
private fun MediaVolumeControls(
    current: Int,
    maximum: Int,
    percent: Int,
    title: String,
    onStep: (Int) -> Unit,
    onOutput: (() -> Unit)? = null,
) {
    val latestCurrent by rememberUpdatedState(current)
    val latestSet by rememberUpdatedState(onStep)
    ScreenScaffold { padding ->
        // Same Wear Material 3 Stepper and side-arc volume indicator as the
        // Horologist media control template. Attach our stable V11 rotary
        // behavior to the low-level API, not its view-model rotary wrapper.
        HorologistVolumeScreen(
            volume = { VolumeUiState(current = latestCurrent, max = maximum, min = 0) },
            increaseVolume = { latestSet((latestCurrent + 1).coerceAtMost(maximum)) },
            decreaseVolume = { latestSet((latestCurrent - 1).coerceAtLeast(0)) },
            modifier = Modifier.fillMaxSize().padding(padding)
                .then(volumeCrownModifier(current, maximum, onStep)),
            showVolumeIndicator = true,
            colorScheme = MaterialTheme.colorScheme,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
            ) {
                Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                // The middle region is height constrained by the native top/bottom
                // Stepper buttons. Put the output switcher beside the readout, not
                // below it. Native Stepper owns touch and accessibility steps.
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.heightIn(min = 44.dp).testTag("wear-volume-value"),
                    ) {
                        Text("$percent%", style = MaterialTheme.typography.displaySmall)
                    }
                    if (onOutput != null) {
                        FilledTonalIconButton(
                            onClick = onOutput,
                            modifier = Modifier.size(44.dp).testTag("wear-volume-output"),
                        ) { Icon(Icons.Rounded.BluetoothAudio, stringResource(R.string.volume_output)) }
                    }
                }
            }
        }
    }
}
