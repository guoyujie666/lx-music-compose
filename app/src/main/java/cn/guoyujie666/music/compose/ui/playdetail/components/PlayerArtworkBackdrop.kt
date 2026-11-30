package cn.guoyujie666.music.compose.ui.playdetail.components

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.util.LruCache
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.memory.MemoryCache
import coil.request.ImageRequest
import coil.request.SuccessResult
import coil.size.Precision
import coil.size.Scale
import com.materialkolor.quantize.QuantizerCelebi
import com.materialkolor.score.Score
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.roundToInt

private const val BACKDROP_SIZE = 128
private const val BACKDROP_SIGMA = 9f
private val artworkCache by lazy { LruCache<MemoryCache.Key, PlayerArtwork>(16) }

internal data class PlayerArtwork(val backdrop: ImageBitmap, val seed: Int?)

/** Use a single tiny Coil decode for both the Gaussian backdrop and the unblurred color sample. */
@Composable
internal fun rememberPlayerArtwork(cover: String?): PlayerArtwork? {
    val context = LocalContext.current
    var artwork by remember(context, cover) { mutableStateOf<PlayerArtwork?>(null) }
    LaunchedEffect(context, cover) {
        if (cover == null) return@LaunchedEffect
        val request = ImageRequest.Builder(context)
            .data(cover)
            .size(BACKDROP_SIZE)
            .scale(Scale.FIT)
            .precision(Precision.EXACT)
            .allowHardware(false)
            .build()
        val result = context.imageLoader.execute(request) as? SuccessResult ?: return@LaunchedEffect
        val cacheKey = result.memoryCacheKey
        val cached = cacheKey?.let(artworkCache::get)
        artwork = cached ?: withContext(Dispatchers.Default) {
            val input = result.drawable.toBitmap()
            val bitmap = Bitmap.createBitmap(BACKDROP_SIZE, BACKDROP_SIZE, Bitmap.Config.ARGB_8888)
            val scale = maxOf(BACKDROP_SIZE.toFloat() / input.width, BACKDROP_SIZE.toFloat() / input.height)
            val matrix = Matrix().apply {
                setScale(scale, scale)
                postTranslate((BACKDROP_SIZE - input.width * scale) / 2, (BACKDROP_SIZE - input.height * scale) / 2)
            }
            Canvas(bitmap).drawBitmap(input, matrix, Paint(Paint.FILTER_BITMAP_FLAG))
            val pixels = IntArray(BACKDROP_SIZE * BACKDROP_SIZE)
            bitmap.getPixels(pixels, 0, BACKDROP_SIZE, 0, 0, BACKDROP_SIZE, BACKDROP_SIZE)
            val seed = artworkSeed(pixels)
            val coroutine = currentCoroutineContext()
            val blurred = gaussianBlurArgb(pixels, BACKDROP_SIZE, BACKDROP_SIZE, BACKDROP_SIGMA) { coroutine.ensureActive() }
            bitmap.setPixels(blurred, 0, BACKDROP_SIZE, 0, 0, BACKDROP_SIZE, BACKDROP_SIZE)
            PlayerArtwork(bitmap.asImageBitmap(), seed).also { if (cacheKey != null) artworkCache.put(cacheKey, it) }
        }
    }
    return artwork
}

@Composable
internal fun PlayerArtworkBackdrop(artwork: PlayerArtwork?, dimCenter: Boolean, modifier: Modifier = Modifier) {
    val surface = MaterialTheme.colorScheme.surface
    val scrim = remember(surface, dimCenter) {
        Brush.verticalGradient(
            0f to surface.copy(alpha = 0.86f),
            0.18f to surface.copy(alpha = 0.81f),
            0.48f to surface.copy(alpha = if (dimCenter) 0.84f else 0.46f),
            0.78f to surface.copy(alpha = 0.87f),
            1f to surface.copy(alpha = 0.96f),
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
internal fun artworkSeed(pixels: IntArray): Int? {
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
internal fun gaussianBlurArgb(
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
