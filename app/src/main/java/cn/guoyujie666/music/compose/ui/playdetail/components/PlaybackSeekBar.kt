package cn.guoyujie666.music.compose.ui.playdetail.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import cn.guoyujie666.music.compose.core.model.PlaybackProgress
import cn.guoyujie666.music.compose.ui.i18n.t
import kotlin.math.PI
import kotlin.math.roundToLong
import kotlin.math.sin

private val seekMarkerWidth = 4.dp
private val seekMarkerHeight = 16.dp
internal val playbackSeekThumbSize = 12.dp

@Composable
internal fun PlaybackSeekBar(
    progress: PlaybackProgress,
    isPlaying: Boolean,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    waveMotionEnabled: Boolean = true,
    scrubFraction: MutableState<Float?> = remember { mutableStateOf(null) },
) {
    val enabled = progress.maxPlayTime > 0L
    val slider = remember { SliderState(progress.progress) }
    var pendingFraction by scrubFraction
    DisposableEffect(scrubFraction, enabled) {
        onDispose { scrubFraction.value = null }
    }
    slider.value = if (enabled) pendingFraction ?: progress.progress else 0f
    val colors = MaterialTheme.colorScheme
    val label = t("playback_position")
    Column(modifier) {
        Slider(
            state = slider,
            onValueChange = { pendingFraction = it; slider.value = it },
            onValueChangeFinished = {
                val selected = pendingFraction
                if (enabled && selected != null) onSeek(seekPositionMs(selected, progress.maxPlayTime))
                pendingFraction = null
            },
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
            enabled = enabled,
            // Preserve the rail endpoints and draw the positioning marker on its centerline.
            thumb = { Spacer(Modifier.size(playbackSeekThumbSize)) },
            track = { state ->
                PlaybackSeekTrack(
                    fraction = { state.coercedValueAsFraction },
                    isPlaying = isPlaying && enabled,
                    activeColor = if (enabled) colors.primary else colors.outlineVariant,
                    trackColor = colors.outlineVariant,
                    waveMotionEnabled = waveMotionEnabled,
                )
            },
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            val elapsed = pendingFraction?.let { seekPositionMs(it, progress.maxPlayTime) }
            Text(
                elapsed?.let(::formatSeekTime) ?: progress.nowPlayTimeStr,
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant,
            )
            Text(progress.maxPlayTimeStr, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
        }
    }
}

@Composable
internal fun PlaybackSeekTrack(
    fraction: () -> Float,
    isPlaying: Boolean,
    activeColor: Color,
    trackColor: Color,
    modifier: Modifier = Modifier,
    waveMotionEnabled: Boolean = true,
) {
    // A newly composed track starts at the amplitude for its current playback state.
    val amplitude by animateFloatAsState(if (isPlaying) 1f else 0f, MaterialTheme.motionScheme.fastEffectsSpec(), label = "seekWaveAmplitude")
    var phase by remember { mutableFloatStateOf(0f) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val moveWave = isPlaying && waveMotionEnabled
    LaunchedEffect(lifecycle, moveWave) {
        if (moveWave) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var previousFrame = withInfiniteAnimationFrameNanos { it }
            while (true) {
                val frame = withInfiniteAnimationFrameNanos { it }
                // 24 dp/s at a wavelength of 40 dp.
                phase = (phase + ((frame - previousFrame) / 1e9 * 0.6).toFloat()) % 1f
                previousFrame = frame
            }
        }
    }

    Spacer(modifier.fillMaxWidth().height(seekMarkerHeight).drawWithCache {
        val wave = Path()
        val stroke = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
        val markerWidth = seekMarkerWidth.toPx()
        val markerHalfTravel = (seekMarkerHeight.toPx() - markerWidth) / 2f
        val wavelength = 40.dp.toPx()
        val sampleStep = 2.dp.toPx()
        val maxAmplitude = 2.34.dp.toPx()
        val taperLength = 8.dp.toPx()
        onDrawBehind {
            val y = center.y
            val endX = size.width * fraction().coerceIn(0f, 1f)
            val head = Offset(endX, y)
            scale(scaleX = if (layoutDirection == LayoutDirection.Rtl) -1f else 1f, scaleY = 1f) {
                if (endX < size.width) {
                    drawLine(trackColor, head, Offset(size.width, y), stroke.width, cap = StrokeCap.Round)
                }
                if (endX > 0f) {
                    val height = maxAmplitude * amplitude
                    if (height > 0f) {
                        val phaseOffset = phase
                        wave.reset()
                        wave.moveTo(0f, y)
                        var x = sampleStep
                        while (x < endX) {
                            val taper = minOf(1f, x / taperLength, (endX - x) / taperLength)
                            val offset = sin((x / wavelength - phaseOffset) * 2.0 * PI).toFloat()
                            wave.lineTo(x, y + offset * height * taper)
                            x += sampleStep
                        }
                        wave.lineTo(endX, y)
                        drawPath(wave, activeColor, style = stroke)
                    } else {
                        drawLine(activeColor, Offset(0f, y), head, stroke.width, cap = StrokeCap.Round)
                    }
                }
                drawLine(
                    activeColor, Offset(endX, y - markerHalfTravel), Offset(endX, y + markerHalfTravel),
                    strokeWidth = markerWidth, cap = StrokeCap.Round,
                )
            }
        }
    })
}

internal fun seekPositionMs(fraction: Float, durationMs: Long): Long =
    (fraction.coerceIn(0f, 1f).toDouble() * durationMs.coerceAtLeast(0L)).roundToLong()

internal fun formatSeekTime(timeMs: Long): String {
    val seconds = timeMs / 1000L
    val minutesText = (seconds / 60L).toString().padStart(2, '0')
    val secondsText = (seconds % 60L).toString().padStart(2, '0')
    return "$minutesText:$secondsText"
}
