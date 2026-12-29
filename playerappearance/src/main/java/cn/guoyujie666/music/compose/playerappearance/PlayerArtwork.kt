package cn.guoyujie666.music.compose.playerappearance

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import com.materialkolor.hct.Hct
import com.materialkolor.quantize.QuantizerCelebi
import com.materialkolor.score.Score
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

const val PLAYER_ARTWORK_SIZE = 128
private const val BACKDROP_SIGMA = 9f
const val MAX_STATIC_BLUR_SIGMA = 16f

/** Maps normalized user blur strength [0f..1f] to Gaussian sigma [0f..maxSigma]. */
fun staticBlurStrengthToSigma(strength: Float, maxSigma: Float = MAX_STATIC_BLUR_SIGMA): Float {
    val clamped = strength.coerceIn(0f, 1f)
    if (clamped <= 0.02f) return 0f
    // Mild ease-in curve so lower values offer fine-grained control between crisp and soft blur.
    return (clamped * clamped * 0.45f + clamped * 0.55f) * maxSigma
}

data class PlayerArtwork(
    val backdrop: ImageBitmap,
    val seed: Int?,
    val paletteColors: List<Int> = emptyList(),
)

/** Sample colors before blurring, so changing blur strength does not change the palette. */
fun createPlayerArtwork(
    input: Bitmap,
    blurSigma: Float = BACKDROP_SIGMA,
    checkCancelled: () -> Unit = {},
): PlayerArtwork {
    val size = PLAYER_ARTWORK_SIZE
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val scale = maxOf(size.toFloat() / input.width, size.toFloat() / input.height)
    val matrix = Matrix().apply {
        setScale(scale, scale)
        postTranslate((size - input.width * scale) / 2, (size - input.height * scale) / 2)
    }
    Canvas(bitmap).drawBitmap(input, matrix, Paint(Paint.FILTER_BITMAP_FLAG))
    val pixels = IntArray(size * size)
    bitmap.getPixels(pixels, 0, size, 0, 0, size, size)
    checkCancelled()
    val population = quantizeArtworkPixels(pixels, size)
    val seed = artworkSeedFromPopulation(population)
    val palette = extractFluidPaletteFromPopulation(population, seed)
    if (blurSigma > 0.15f) {
        val blurred = gaussianBlurArgb(pixels, size, size, blurSigma, checkCancelled)
        bitmap.setPixels(blurred, 0, size, 0, 0, size, size)
    }
    return PlayerArtwork(bitmap.asImageBitmap(), seed, palette)
}

@Composable
fun PlayerArtworkBackdrop(
    artwork: PlayerArtwork?,
    surface: Color,
    modifier: Modifier = Modifier,
    scrimStrength: Float = 1f,
) {
    val scrim = remember(surface, scrimStrength) {
        val s = scrimStrength.coerceIn(0.35f, 1.15f)
        Brush.verticalGradient(
            0f to surface.copy(alpha = (0.86f * s).coerceIn(0f, 0.96f)),
            0.18f to surface.copy(alpha = (0.78f * s).coerceIn(0f, 0.94f)),
            0.48f to surface.copy(alpha = (0.80f * s).coerceIn(0f, 0.95f)),
            0.78f to surface.copy(alpha = (0.85f * s).coerceIn(0f, 0.96f)),
            1f to surface.copy(alpha = (0.94f * s).coerceIn(0f, 0.98f)),
        )
    }
    Box(modifier.background(surface)) {
        Crossfade(artwork?.backdrop, Modifier.matchParentSize(), animationSpec = tween(280), label = "artworkBackdrop") { bitmap ->
            if (bitmap != null) Image(bitmap, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Box(Modifier.matchParentSize().background(scrim))
    }
}

/**
 * Quantizes opaque artwork pixels once (with stride-2 subsampling for large buffers so Celebi
 * quantization runs ~4x faster with identical color fidelity).
 */
private fun quantizeArtworkPixels(pixels: IntArray, width: Int = 0): Map<Int, Int> {
    if (pixels.isEmpty()) return emptyMap()
    val useStride2 = width >= 96 && pixels.size == width * width
    val opaque = IntArray(if (useStride2) (width / 2) * (width / 2) else pixels.size)
    var count = 0
    if (useStride2) {
        var y = 0
        while (y < width) {
            val row = y * width
            var x = 0
            while (x < width) {
                val pixel = pixels[row + x]
                if (pixel ushr 24 >= 224) opaque[count++] = pixel or 0xFF000000.toInt()
                x += 2
            }
            y += 2
        }
    } else {
        for (pixel in pixels) {
            if (pixel ushr 24 >= 224) opaque[count++] = pixel or 0xFF000000.toInt()
        }
    }
    if (count == 0) return emptyMap()
    return QuantizerCelebi.quantize(opaque.copyOf(count), maxColors = 48)
}

/** Ignore transparent padding and rank image swatches with Material's HCT seed scorer. */
fun artworkSeed(pixels: IntArray): Int? = artworkSeedFromPopulation(quantizeArtworkPixels(pixels))

/**
 * Selects a standard, elegant, cover-faithful seed color in HCT space:
 * 1. Uses Material 3's standard [Score.score] for chromatic covers.
 * 2. On moody/dark/vintage covers where default [Score] filters out low-chroma hues,
 *    performs an HCT-weighted pass so the true warm/cool hue wins instead of falling back to purple.
 * 3. On genuinely monochrome covers, returns a clean neutral swatch rather than forcing artificial color.
 * 4. Gently tames extreme neon chroma / crushed tones in HCT while preserving exact hue.
 */
internal fun artworkSeedFromPopulation(population: Map<Int, Int>): Int? {
    if (population.isEmpty()) return null
    val totalPixels = population.values.sum().coerceAtLeast(1).toDouble()

    // 1. Standard Material 3 Score candidates
    val scored = Score.score(population, desired = 6, fallbackColorArgb = null)
    val standardPick = scored.firstOrNull { argb ->
        val hct = Hct.fromInt(argb)
        hct.chroma >= 12.0 && hct.tone in 12.0..92.0
    }
    if (standardPick != null) {
        return refineSeedHct(standardPick)
    }

    // 2. HCT-weighted pass for moody/vintage/warm-dark covers
    var bestChromatic: Int? = null
    var bestChromaticScore = 0.0
    var bestNeutral: Int? = null
    var bestNeutralWeight = -1.0

    for ((argb, count) in population) {
        val proportion = count / totalPixels
        val hct = Hct.fromInt(argb)
        val toneDistance = abs(hct.tone - 50.0) / 50.0
        val toneWeight = (1.0 - toneDistance * 0.65).coerceAtLeast(0.15)
        if (proportion >= 0.010 && hct.chroma >= 9.0 && hct.tone in 10.0..92.0) {
            val score = proportion * (0.45 + (hct.chroma.coerceAtMost(64.0) / 56.0)) * toneWeight
            if (score > bestChromaticScore) {
                bestChromaticScore = score
                bestChromatic = argb
            }
        }
        val neutralWeight = proportion * toneWeight
        if (neutralWeight > bestNeutralWeight) {
            bestNeutralWeight = neutralWeight
            bestNeutral = argb
        }
    }

    val chosen = bestChromatic ?: scored.firstOrNull() ?: bestNeutral ?: return null
    return refineSeedHct(chosen)
}

private fun refineSeedHct(argb: Int): Int {
    val hct = Hct.fromInt(argb)
    // Keep genuinely neutral/monochrome covers clean neutral without artificial tinting.
    if (hct.chroma < 8.5) {
        return Hct.from(hct.hue, hct.chroma.coerceAtMost(5.0), hct.tone.coerceIn(32.0, 72.0)).toInt()
    }
    // Hue-aware HCT calibration so all 360° hues (gold/yellow, mint/cyan, coral/red, cobalt/violet)
    // stay true-to-cover and visually refined on OLED instead of turning muddy or neon.
    val hue = hct.hue
    val bounds = when {
        hue in 65.0..112.0 -> doubleArrayOf(22.0, 70.0, 56.0, 82.0)   // Warm amber / gold / yellow
        hue in 112.0..225.0 -> doubleArrayOf(20.0, 66.0, 44.0, 72.0)  // Emerald / mint / cyan / sky
        hue in 225.0..315.0 -> doubleArrayOf(20.0, 64.0, 38.0, 64.0)  // Cobalt / indigo / violet
        else -> doubleArrayOf(20.0, 68.0, 40.0, 66.0)                 // Rose / coral / crimson / orange
    }
    val refinedChroma = hct.chroma.coerceIn(bounds[0], bounds[1])
    val refinedTone = hct.tone.coerceIn(bounds[2], bounds[3])
    return Hct.from(hue, refinedChroma, refinedTone).toInt()
}

/**
 * Extracts 6 harmonious, perceptually distinct ARGB colors for the AGSL fluid backdrop.
 * Falls back to tonal/hue-shifted derivations from [seed] when the artwork is near-monochrome.
 */
fun extractFluidPalette(pixels: IntArray, seed: Int?): List<Int> =
    extractFluidPaletteFromPopulation(quantizeArtworkPixels(pixels), seed)

private fun extractFluidPaletteFromPopulation(population: Map<Int, Int>, seed: Int?): List<Int> {
    val ranked = if (population.isNotEmpty()) {
        val scored = Score.score(population, desired = 6, fallbackColorArgb = null)
        val byPop = population.entries.sortedByDescending { it.value }.map { it.key }
        (scored + byPop).distinct()
    } else {
        emptyList()
    }

    val picked = mutableListOf<Int>()
    val pickedHues = mutableListOf<Double>()
    for (argb in ranked) {
        if (picked.size >= 6) break
        val hsl = argbToHsl(argb)
        // Skip extreme pure black/white pixels when better chromatic candidates exist
        if (picked.isNotEmpty() && (hsl[2] < 0.06f || hsl[2] > 0.94f)) continue
        val hct = Hct.fromInt(argb)
        val distinctRgb = picked.all { existing -> colorDistance(existing, argb) >= 0.16f }
        val distinctHue = hct.chroma < 12.0 || pickedHues.all { existingHue ->
            val diff = abs(existingHue - hct.hue)
            min(diff, 360.0 - diff) >= 22.0
        }
        if ((distinctRgb && distinctHue) || picked.isEmpty()) {
            picked.add(normalizeFluidSwatch(argb))
            pickedHues.add(hct.hue)
        }
    }
    // Second pass with relaxed RGB-only distance if strict hue separation picked fewer than 6
    if (picked.size < 6) {
        for (argb in ranked) {
            if (picked.size >= 6) break
            val hsl = argbToHsl(argb)
            if (hsl[2] < 0.06f || hsl[2] > 0.94f) continue
            if (picked.all { existing -> colorDistance(existing, argb) >= 0.12f }) {
                picked.add(normalizeFluidSwatch(argb))
            }
        }
    }

    val base = picked.firstOrNull() ?: seed ?: LxFallbackThemeSeed
    val baseHsl = argbToHsl(base)
    val derivations = listOf(
        floatArrayOf((baseHsl[0] + 18f) % 360f, (baseHsl[1] * 1.05f).coerceIn(0.18f, 0.78f), (baseHsl[2] * 1.18f).coerceIn(0.24f, 0.62f)),
        floatArrayOf((baseHsl[0] + 340f) % 360f, (baseHsl[1] * 0.95f).coerceIn(0.16f, 0.75f), (baseHsl[2] * 0.80f).coerceIn(0.14f, 0.48f)),
        floatArrayOf((baseHsl[0] + 38f) % 360f, (baseHsl[1] * 0.88f).coerceIn(0.15f, 0.72f), (baseHsl[2] * 0.92f).coerceIn(0.18f, 0.54f)),
        floatArrayOf((baseHsl[0] + 315f) % 360f, (baseHsl[1] * 1.10f).coerceIn(0.18f, 0.80f), (baseHsl[2] * 1.08f).coerceIn(0.22f, 0.58f)),
        floatArrayOf((baseHsl[0] + 12f) % 360f, (baseHsl[1] * 0.70f).coerceIn(0.10f, 0.60f), (baseHsl[2] * 0.65f).coerceIn(0.10f, 0.36f)),
        floatArrayOf((baseHsl[0] + 52f) % 360f, (baseHsl[1] * 0.90f).coerceIn(0.14f, 0.74f), (baseHsl[2] * 0.88f).coerceIn(0.16f, 0.50f)),
    )
    var dIdx = 0
    while (picked.size < 6) {
        val h = derivations[dIdx % derivations.size]
        picked.add(hslToArgb(h[0], h[1], h[2]))
        dIdx++
    }
    return picked
}

private fun normalizeFluidSwatch(argb: Int): Int {
    val hsl = argbToHsl(argb)
    val s = hsl[1].coerceIn(0.12f, 0.82f)
    val l = hsl[2].coerceIn(0.14f, 0.66f)
    return hslToArgb(hsl[0], s, l)
}

private fun colorDistance(a: Int, b: Int): Float {
    val dr = (((a ushr 16) and 255) - ((b ushr 16) and 255)) / 255f
    val dg = (((a ushr 8) and 255) - ((b ushr 8) and 255)) / 255f
    val db = ((a and 255) - (b and 255)) / 255f
    return kotlin.math.sqrt(dr * dr + dg * dg + db * db)
}

private fun argbToHsl(argb: Int): FloatArray {
    val r = ((argb ushr 16) and 255) / 255f
    val g = ((argb ushr 8) and 255) / 255f
    val b = (argb and 255) / 255f
    val cMax = max(r, max(g, b))
    val cMin = min(r, min(g, b))
    val delta = cMax - cMin
    val l = (cMax + cMin) * 0.5f
    val s = if (delta == 0f) 0f else delta / (1f - abs(2f * l - 1f))
    val h = when {
        delta == 0f -> 0f
        cMax == r -> 60f * (((g - b) / delta) % 6f)
        cMax == g -> 60f * (((b - r) / delta) + 2f)
        else -> 60f * (((r - g) / delta) + 4f)
    }.let { if (it < 0f) it + 360f else it }
    return floatArrayOf(h, s.coerceIn(0f, 1f), l.coerceIn(0f, 1f))
}

private fun hslToArgb(h: Float, s: Float, l: Float): Int {
    val c = (1f - abs(2f * l - 1f)) * s
    val x = c * (1f - abs((h / 60f) % 2f - 1f))
    val m = l - c * 0.5f
    val (r1, g1, b1) = when {
        h < 60f -> Triple(c, x, 0f)
        h < 120f -> Triple(x, c, 0f)
        h < 180f -> Triple(0f, c, x)
        h < 240f -> Triple(0f, x, c)
        h < 300f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    val r = ((r1 + m) * 255f).roundToInt().coerceIn(0, 255)
    val g = ((g1 + m) * 255f).roundToInt().coerceIn(0, 255)
    val b = ((b1 + m) * 255f).roundToInt().coerceIn(0, 255)
    return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
}

/** Separable, edge-clamped Gaussian in premultiplied RGBA, so transparent covers do not form dark halos. */
fun gaussianBlurArgb(
    pixels: IntArray,
    width: Int,
    height: Int,
    sigma: Float,
    checkCancelled: () -> Unit = {},
): IntArray {
    val radius = ceil(sigma * 3).toInt()
    val kernel = FloatArray(2 * radius + 1) { index ->
        val distance = (index - radius) / sigma
        exp(-0.5f * distance * distance)
    }
    val sum = kernel.sum()
    for (i in kernel.indices) kernel[i] /= sum

    val premultiplied = FloatArray(pixels.size * 4)
    for (i in pixels.indices) {
        val pixel = pixels[i]
        val alpha = pixel ushr 24
        val factor = alpha / 255f
        premultiplied[i * 4] = alpha.toFloat()
        premultiplied[i * 4 + 1] = ((pixel ushr 16) and 255) * factor
        premultiplied[i * 4 + 2] = ((pixel ushr 8) and 255) * factor
        premultiplied[i * 4 + 3] = (pixel and 255) * factor
    }

    fun convolve(source: FloatArray, across: Boolean): FloatArray {
        val result = FloatArray(source.size)
        for (y in 0 until height) {
            checkCancelled()
            for (x in 0 until width) {
                val dest = (y * width + x) * 4
                for (i in kernel.indices) {
                    val offset = i - radius
                    val sampleX = if (across) (x + offset).coerceIn(0, width - 1) else x
                    val sampleY = if (across) y else (y + offset).coerceIn(0, height - 1)
                    val sample = (sampleY * width + sampleX) * 4
                    val weight = kernel[i]
                    for (channel in 0..3) result[dest + channel] += source[sample + channel] * weight
                }
            }
        }
        return result
    }

    val result = convolve(convolve(premultiplied, across = true), across = false)
    return IntArray(pixels.size) { i ->
        val base = i * 4
        val alpha = result[base].roundToInt().coerceIn(0, 255)
        if (alpha == 0) 0 else {
            val unpremultiply = 255f / result[base]
            val red = (result[base + 1] * unpremultiply).roundToInt().coerceIn(0, 255)
            val green = (result[base + 2] * unpremultiply).roundToInt().coerceIn(0, 255)
            val blue = (result[base + 3] * unpremultiply).roundToInt().coerceIn(0, 255)
            (alpha shl 24) or (red shl 16) or (green shl 8) or blue
        }
    }
}
