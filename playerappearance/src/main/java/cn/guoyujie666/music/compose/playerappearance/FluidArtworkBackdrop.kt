package cn.guoyujie666.music.compose.playerappearance

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.sin

/**
 * Animated 6-blob liquid fluid AGSL backdrop:
 * - API 33+: Runs a GPU RuntimeShader with 6 orbiting color blobs, liquid domain warping,
 *   directional wave track-change transitions with frontier refraction glow, interactive touch
 *   ripples, playback-aware flow speed modulation, and dark/light readability protection.
 * - API 24-32 (or shader failure): Smoothly falls back to a lightweight animated Canvas radial
 *   mesh with identical 6-color palette harmony.
 */
@Composable
fun FluidArtworkBackdrop(
    artwork: PlayerArtwork?,
    surface: Color,
    modifier: Modifier = Modifier,
    isPlaying: Boolean = true,
    lyricsMode: Boolean = false,
    reduceMotion: Boolean = false,
    transitionDirection: Float = 1f,
    paused: Boolean = false,
    enableTouchRipple: Boolean = false,
) {
    val dark = surface.luminance() < 0.5f
    val targetPalette = remember(artwork?.paletteColors, surface, dark) {
        resolveSixFluidColors(artwork?.paletteColors, surface, dark)
    }

    var oldPalette by remember { mutableStateOf(targetPalette) }
    var newPalette by remember { mutableStateOf(targetPalette) }
    val transitionProgress = remember { Animatable(1f) }
    val transitionSurge = remember { Animatable(0f) }

    LaunchedEffect(targetPalette) {
        if (targetPalette != newPalette) {
            oldPalette = newPalette
            newPalette = targetPalette
            if (reduceMotion) {
                transitionProgress.snapTo(1f)
                transitionSurge.snapTo(0f)
            } else {
                transitionProgress.snapTo(0f)
                transitionSurge.snapTo(1f)
                transitionProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = 820, easing = FastOutSlowInEasing),
                )
                transitionSurge.animateTo(
                    targetValue = 0f,
                    animationSpec = tween(durationMillis = 480, easing = FastOutSlowInEasing),
                )
            }
        }
    }

    // Continuous time accumulator modulated by playback state (throttled to ~30fps on watch, paused during gestures)
    val fluidTime = remember { mutableFloatStateOf(0f) }
    val touchPos = remember { mutableStateOf(Offset(0.5f, 0.5f)) }
    val touchVel = remember { mutableStateOf(Offset.Zero) }
    val touchStrength = remember { mutableFloatStateOf(0f) }

    LaunchedEffect(isPlaying, reduceMotion, paused) {
        if (reduceMotion || paused) return@LaunchedEffect
        var lastNanos = 0L
        var speed = if (isPlaying) 1.0f else 0.12f
        while (true) {
            withFrameNanos { now ->
                if (lastNanos != 0L) {
                    val dt = ((now - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.08f)
                    val targetSpeed = if (isPlaying) 1.0f else 0.10f
                    speed += (targetSpeed - speed) * (dt * 3.5f).coerceAtMost(1f)
                    fluidTime.floatValue += dt * speed
                    if (touchStrength.floatValue > 0.001f) {
                        touchStrength.floatValue = (touchStrength.floatValue - dt * 1.45f).coerceAtLeast(0f)
                        touchVel.value = Offset(touchVel.value.x * 0.90f, touchVel.value.y * 0.90f)
                    }
                }
                lastNanos = now
            }
            val frameGapMs = if (!isPlaying && touchStrength.floatValue <= 0.001f && transitionProgress.value >= 0.999f) {
                80L
            } else {
                32L
            }
            delay(frameGapMs)
        }
    }

    val touchModifier = if (reduceMotion || !enableTouchRipple) {
        Modifier
    } else {
        Modifier.pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Final)
                    val change = event.changes.firstOrNull() ?: continue
                    if (change.pressed && !change.previousPressed) {
                        val w = size.width.coerceAtLeast(1).toFloat()
                        val h = size.height.coerceAtLeast(1).toFloat()
                        val norm = Offset((change.position.x / w).coerceIn(0f, 1f), (change.position.y / h).coerceIn(0f, 1f))
                        touchPos.value = norm
                        touchVel.value = Offset.Zero
                        touchStrength.floatValue = 0.85f
                    }
                }
            }
        }
    }

    val brightness = when {
        dark && lyricsMode -> 0.66f
        dark -> 0.86f
        lyricsMode -> 0.92f
        else -> 0.98f
    }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        AgslFluidSurface(
            modifier = modifier.then(touchModifier),
            surface = surface,
            oldPalette = oldPalette,
            newPalette = newPalette,
            timeProvider = { fluidTime.floatValue },
            brightness = brightness,
            dark = dark,
            touchPosProvider = { touchPos.value },
            touchVelProvider = { touchVel.value },
            touchStrengthProvider = { touchStrength.floatValue },
            transitionProgressProvider = { transitionProgress.value },
            transitionDirection = transitionDirection,
            transitionSurgeProvider = { transitionSurge.value },
        )
    } else {
        CanvasFluidFallback(
            modifier = modifier.then(touchModifier),
            surface = surface,
            palette = newPalette,
            timeProvider = { fluidTime.floatValue },
            brightness = brightness,
            dark = dark,
        )
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun AgslFluidSurface(
    modifier: Modifier,
    surface: Color,
    oldPalette: List<Color>,
    newPalette: List<Color>,
    timeProvider: () -> Float,
    brightness: Float,
    dark: Boolean,
    touchPosProvider: () -> Offset,
    touchVelProvider: () -> Offset,
    touchStrengthProvider: () -> Float,
    transitionProgressProvider: () -> Float,
    transitionDirection: Float,
    transitionSurgeProvider: () -> Float,
) {
    val shader = remember {
        runCatching { RuntimeShader(FLUID_AGSL_SHADER) }.getOrNull()
    }
    if (shader == null) {
        CanvasFluidFallback(modifier, surface, newPalette, timeProvider, brightness, dark)
        return
    }

    val shaderBrush = remember(shader) { ShaderBrush(shader) }
    val baseFill = if (dark) {
        val p0 = newPalette.firstOrNull() ?: Color(0xFF1D1A22)
        Color(p0.red * 0.38f, p0.green * 0.38f, p0.blue * 0.38f, 1f)
    } else surface
    Box(modifier.background(baseFill)) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width.coerceAtLeast(1f)
            val h = size.height.coerceAtLeast(1f)
            val touchPos = touchPosProvider()
            val touchVel = touchVelProvider()
            shader.setFloatUniform("resolution", w, h)
            shader.setFloatUniform("time", timeProvider())
            shader.setFloatUniform("brightness", brightness)
            shader.setFloatUniform("vignetteFloor", if (dark) 0.82f else 0.94f)
            shader.setFloatUniform("touchPosition", touchPos.x, touchPos.y)
            shader.setFloatUniform("touchVelocity", touchVel.x, touchVel.y)
            shader.setFloatUniform("touchStrength", touchStrengthProvider())
            shader.setFloatUniform("transitionProgress", transitionProgressProvider())
            shader.setFloatUniform("transitionDirection", transitionDirection)
            shader.setFloatUniform("transitionSurge", transitionSurgeProvider())

            for (i in 0 until 6) {
                val oc = oldPalette[i]
                val nc = newPalette[i]
                shader.setFloatUniform("oldColor$i", oc.red, oc.green, oc.blue)
                shader.setFloatUniform("newColor$i", nc.red, nc.green, nc.blue)
            }
            drawRect(brush = shaderBrush)
        }
    }
}

@Composable
private fun CanvasFluidFallback(
    modifier: Modifier,
    surface: Color,
    palette: List<Color>,
    timeProvider: () -> Float,
    brightness: Float,
    dark: Boolean,
) {
    val baseFill = if (dark) {
        val p0 = palette.firstOrNull() ?: Color(0xFF1D1A22)
        Color(p0.red * 0.42f, p0.green * 0.42f, p0.blue * 0.42f, 1f)
    } else surface
    Canvas(modifier.background(baseFill)) {
        val time = timeProvider()
        val w = size.width
        val h = size.height
        val baseRadius = maxOf(w, h) * 0.78f
        val centers = arrayOf(
            Offset(w * (0.22f + sin(time * 0.22f) * 0.22f), h * (0.26f + cos(time * 0.17f) * 0.20f)),
            Offset(w * (0.76f + cos(time * 0.19f + 1.2f) * 0.20f), h * (0.28f + sin(time * 0.21f + 1.2f) * 0.22f)),
            Offset(w * (0.25f + cos(time * 0.23f + 2.6f) * 0.22f), h * (0.74f + sin(time * 0.18f + 2.6f) * 0.20f)),
            Offset(w * (0.74f + sin(time * 0.20f + 4.1f) * 0.20f), h * (0.72f + cos(time * 0.16f + 4.1f) * 0.22f)),
        )
        val alpha = if (dark) (0.72f * brightness).coerceIn(0.32f, 0.78f) else 0.48f
        for (i in centers.indices) {
            val c = palette[i % palette.size]
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(c.copy(alpha = alpha), Color.Transparent),
                    center = centers[i],
                    radius = baseRadius,
                ),
                radius = baseRadius,
                center = centers[i],
            )
        }
    }
}

private fun resolveSixFluidColors(paletteArgb: List<Int>?, surface: Color, dark: Boolean): List<Color> {
    val raw = if (!paletteArgb.isNullOrEmpty()) {
        List(6) { i -> Color(paletteArgb[i % paletteArgb.size]) }
    } else {
        val fallback = if (dark) Color(0xFF4A3326) else Color(0xFFDCC3B4)
        listOf(
            fallback,
            Color(0xFF5D4037),
            Color(0xFF3E2723),
            Color(0xFF6D4C41),
            Color(0xFF2E1E19),
            Color(0xFF4E342E),
        )
    }
    return raw.mapIndexed { index, color ->
        if (dark) {
            // Rich luminous glass chroma: keep vivid cover color without muddy darkening or black edges.
            val luma = color.red * 0.2126f + color.green * 0.7152f + color.blue * 0.0722f
            val gain = if (index % 2 == 0) 0.88f else 0.74f
            val lift = if (luma < 0.18f) 0.06f else 0.02f
            val r = (luma + (color.red - luma) * 1.28f) * gain + lift
            val g = (luma + (color.green - luma) * 1.28f) * gain + lift
            val b = (luma + (color.blue - luma) * 1.28f) * gain + lift
            Color(
                red = r.coerceIn(0.04f, 0.78f),
                green = g.coerceIn(0.04f, 0.78f),
                blue = b.coerceIn(0.04f, 0.78f),
                alpha = 1f,
            )
        } else {
            // Soft pastel tint for light mode
            Color(
                red = (color.red * 0.34f + surface.red * 0.66f).coerceIn(0.60f, 0.98f),
                green = (color.green * 0.34f + surface.green * 0.66f).coerceIn(0.60f, 0.98f),
                blue = (color.blue * 0.34f + surface.blue * 0.66f).coerceIn(0.60f, 0.98f),
                alpha = 1f,
            )
        }
    }
}

private const val FLUID_AGSL_SHADER = """
uniform float2 resolution;
uniform float time;
uniform float brightness;
uniform float vignetteFloor;
uniform float2 touchPosition;
uniform float2 touchVelocity;
uniform float touchStrength;
uniform float transitionProgress;
uniform float transitionDirection;
uniform float transitionSurge;
uniform float3 oldColor0;
uniform float3 oldColor1;
uniform float3 oldColor2;
uniform float3 oldColor3;
uniform float3 oldColor4;
uniform float3 oldColor5;
uniform float3 newColor0;
uniform float3 newColor1;
uniform float3 newColor2;
uniform float3 newColor3;
uniform float3 newColor4;
uniform float3 newColor5;

half4 main(float2 fragCoord) {
    float2 uv = fragCoord / resolution;
    float2 centered = uv - 0.5;
    float radius = length(centered);

    // Directional physical impulse during track change
    float surgeForce = -transitionDirection * transitionSurge;

    float2 flow = float2(
        sin(uv.y * 4.6 + time * 0.28) * 0.052 + cos(uv.y * 2.4 - time * 0.16) * 0.030 + surgeForce * 0.20,
        cos(uv.x * 4.1 - time * 0.24) * 0.052 + sin(uv.x * 2.7 + time * 0.18) * 0.030
    );

    float2 q = uv + flow;

    // Interactive touch ripple displacement
    float2 touchDelta = q - touchPosition;
    float touchDistSq = dot(touchDelta, touchDelta);
    float touchInfluence = exp(-touchDistSq * 8.0) * touchStrength;
    float touchSpeed = min(length(touchVelocity), 3.0);
    q -= touchDelta * 0.11 * touchInfluence;
    q -= touchVelocity * (0.018 + touchSpeed * 0.006) * touchInfluence;

    // 6 orbiting organic fluid blobs
    float2 p0 = float2(0.18 + sin(time * 0.22) * 0.36, 0.22 + cos(time * 0.17) * 0.34);
    float2 p1 = float2(0.50 + cos(time * 0.18 + 1.2) * 0.38, 0.20 + sin(time * 0.23 + 1.2) * 0.34);
    float2 p2 = float2(0.82 + sin(time * 0.20 + 2.4) * 0.35, 0.24 + cos(time * 0.16 + 2.4) * 0.35);
    float2 p3 = float2(0.18 + cos(time * 0.24 + 3.6) * 0.36, 0.78 + sin(time * 0.19 + 3.6) * 0.34);
    float2 p4 = float2(0.50 + sin(time * 0.17 + 4.8) * 0.38, 0.80 + cos(time * 0.22 + 4.8) * 0.34);
    float2 p5 = float2(0.82 + cos(time * 0.21 + 5.7) * 0.35, 0.76 + sin(time * 0.18 + 5.7) * 0.35);

    float2 d0 = q - p0;
    float2 d1 = q - p1;
    float2 d2 = q - p2;
    float2 d3 = q - p3;
    float2 d4 = q - p4;
    float2 d5 = q - p5;
    float w0 = exp(-dot(d0, d0) * 6.2);
    float w1 = exp(-dot(d1, d1) * 6.2);
    float w2 = exp(-dot(d2, d2) * 6.2);
    float w3 = exp(-dot(d3, d3) * 6.2);
    float w4 = exp(-dot(d4, d4) * 6.2);
    float w5 = exp(-dot(d5, d5) * 6.2);
    float totalWeight = max(w0 + w1 + w2 + w3 + w4 + w5, 0.0001);

    half3 oldFluidColor = (
        half3(oldColor0) * half(w0) + half3(oldColor1) * half(w1) + half3(oldColor2) * half(w2) +
        half3(oldColor3) * half(w3) + half3(oldColor4) * half(w4) + half3(oldColor5) * half(w5)
    ) / half(totalWeight);

    half3 newFluidColor = (
        half3(newColor0) * half(w0) + half3(newColor1) * half(w1) + half3(newColor2) * half(w2) +
        half3(newColor3) * half(w3) + half3(newColor4) * half(w4) + half3(newColor5) * half(w5)
    ) / half(totalWeight);

    // Liquid Domain Warping for organic watercolor / ink diffusion during transitions
    float2 warp = float2(
        sin(uv.y * 5.2 + time * 0.32 + q.x * 2.1) * 0.14 + cos(uv.y * 2.8 - time * 0.21) * 0.08,
        cos(uv.x * 5.2 - time * 0.32 + q.y * 2.1) * 0.14 + sin(uv.x * 2.8 + time * 0.21) * 0.08
    );
    float2 warped = uv + warp;

    float blendFactor;
    if (transitionDirection > 0.5) {
        float waveEdge = 1.35 - transitionProgress * 1.70;
        blendFactor = smoothstep(waveEdge - 0.30, waveEdge + 0.20, warped.x);
    } else if (transitionDirection < -0.5) {
        float waveEdge = -0.35 + transitionProgress * 1.70;
        blendFactor = 1.0 - smoothstep(waveEdge - 0.20, waveEdge + 0.30, warped.x);
    } else {
        blendFactor = transitionProgress;
    }
    blendFactor = clamp(blendFactor, 0.0, 1.0);

    half3 fluidColor = mix(oldFluidColor, newFluidColor, half(blendFactor));

    // Refraction glow / chroma boost along moving wave frontier
    float frontier = sin(blendFactor * 3.14159265);
    fluidColor = mix(fluidColor, max(oldFluidColor, newFluidColor), half(frontier * 0.25));
    fluidColor += half3(frontier * 0.042);

    // Full edge-to-edge liquid glass sheen without harsh black edge vignette
    float glassWave = sin((uv.x * 2.8 - uv.y * 2.5) + time * 0.26 + warp.x * 4.2);
    float caustic = pow(clamp(glassWave * 0.5 + 0.5, 0.0, 1.0), 3.2) * smoothstep(0.78, 0.05, radius);
    half luminance = dot(fluidColor, half3(0.2126, 0.7152, 0.0722));
    fluidColor = mix(half3(luminance), fluidColor, half(1.18));
    fluidColor += fluidColor * half(caustic * 0.28) + half3(caustic * 0.018);
    float vignette = smoothstep(0.36, 0.78, radius);
    fluidColor *= half(brightness * mix(1.04, vignetteFloor, vignette));
    return half4(fluidColor, 1.0);
}
"""
