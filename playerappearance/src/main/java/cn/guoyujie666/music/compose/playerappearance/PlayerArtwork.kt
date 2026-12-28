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
import com.materialkolor.quantize.QuantizerCelebi
import com.materialkolor.score.Score
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.roundToInt

const val PLAYER_ARTWORK_SIZE = 128
private const val BACKDROP_SIGMA = 9f

data class PlayerArtwork(
    val backdrop: ImageBitmap,
    val seed: Int?,
    val meshColors: List<Int>? = null,
)

/** Sample colors before blurring, so changing blur strength does not change the palette. */
fun createPlayerArtwork(input: Bitmap, blurSigma: Float = BACKDROP_SIGMA, checkCancelled: () -> Unit = {}): PlayerArtwork {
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
    val seed = artworkSeed(pixels)
    val meshColors = sampleMeshColors(pixels, size, size)
    val blurred = gaussianBlurArgb(pixels, size, size, blurSigma, checkCancelled)
    bitmap.setPixels(blurred, 0, size, 0, 0, size, size)
    return PlayerArtwork(bitmap.asImageBitmap(), seed, meshColors)
}

@Composable
fun PlayerArtworkBackdrop(artwork: PlayerArtwork?, surface: Color, modifier: Modifier = Modifier, scrimStrength: Float = 1f) {
    val scrim = remember(surface, scrimStrength) {
        Brush.verticalGradient(
            0f to surface.copy(alpha = 0.86f * scrimStrength),
            0.18f to surface.copy(alpha = 0.81f * scrimStrength),
            0.48f to surface.copy(alpha = 0.84f * scrimStrength),
            0.78f to surface.copy(alpha = 0.87f * scrimStrength),
            1f to surface.copy(alpha = 0.96f * scrimStrength),
        )
    }
    Box(modifier.background(surface)) {
        Crossfade(artwork?.backdrop, Modifier.matchParentSize(), animationSpec = tween(280), label = "artworkBackdrop") { bitmap ->
            if (bitmap != null) Image(bitmap, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Box(Modifier.matchParentSize().background(scrim))
    }
}

/** Ignore transparent padding and rank image swatches with Material's seed scorer. */
fun artworkSeed(pixels: IntArray): Int? {
    val opaque = IntArray(pixels.size)
    var count = 0
    for (pixel in pixels) {
        if (pixel ushr 24 >= 224) opaque[count++] = pixel or 0xFF000000.toInt()
    }
    if (count == 0) return null
    val population = QuantizerCelebi.quantize(opaque.copyOf(count), maxColors = 32)
    return Score.score(population, desired = 1, fallbackColorArgb = null).firstOrNull()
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
