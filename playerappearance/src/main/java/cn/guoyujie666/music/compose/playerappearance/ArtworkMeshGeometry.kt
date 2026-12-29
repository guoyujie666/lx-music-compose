package cn.guoyujie666.music.compose.playerappearance

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

/** Nine representative colors from the same unblurred crop used for the existing palette. */
internal fun sampleMeshColors(pixels: IntArray, width: Int, height: Int): List<Int>? {
    if (width < 3 || height < 3 || pixels.size != width * height) return null
    val sums = Array(9) { LongArray(4) }
    val total = LongArray(4)
    for (y in 0 until height) for (x in 0 until width) {
        val pixel = pixels[y * width + x]
        val alpha = (pixel ushr 24).toLong()
        if (alpha == 0L) continue
        val region = sums[(y * 3 / height) * 3 + x * 3 / width]
        region[0] += alpha
        region[1] += ((pixel ushr 16) and 255) * alpha
        region[2] += ((pixel ushr 8) and 255) * alpha
        region[3] += (pixel and 255) * alpha
    }
    for (region in sums) for (i in 0..3) total[i] += region[i]
    if (total[0] == 0L) return null
    return sums.map { region ->
        val s = if (region[0] == 0L) total else region
        (0xff000000.toInt() or ((s[1] / s[0]).toInt() shl 16) or
            ((s[2] / s[0]).toInt() shl 8) or (s[3] / s[0]).toInt())
    }
}

internal const val MESH_SUBDIVISIONS = 24 // two 12-segment patches per dimension
internal const val MESH_LOOP_NANOS = 360_000_000_000L

/** Primitive arrays are retained by each mesh. Only position data changes each frame. */
internal class ArtworkMeshGeometry(palette: List<Int>, val subdivisions: Int = MESH_SUBDIVISIONS) {
    init { require(subdivisions >= 2 && subdivisions % 2 == 0) }
    private val colors = enhanceMeshPalette(palette)
    private val axisSize = subdivisions + 1
    private val half = subdivisions / 2
    private val controls = FloatArray(18)
    val vertices = FloatArray(axisSize * axisSize * 2)
    // Fine tessellation plus smoothstep color interpolation makes patch boundaries soft.
    val vertexColors = IntArray(axisSize * axisSize) { index ->
        val x = index % axisSize
        val y = index / axisSize
        val cellX = (x / half).coerceAtMost(1)
        val cellY = (y / half).coerceAtMost(1)
        val u = ease((x - cellX * half).toFloat() / half)
        val v = ease((y - cellY * half).toFloat() / half)
        val i = cellY * 3 + cellX
        bilerpColor(colors[i], colors[i + 1], colors[i + 3], colors[i + 4], u, v)
    }

    fun update(phaseNanos: Long, width: Float, height: Float) {
        val t = (phaseNanos % MESH_LOOP_NANOS).toDouble() / 1_000_000_000.0
        // Faster, wider motion, with all edge vertices still fixed to their
        // viewport edge. The center is a strict convex combination of the
        // four moving edge points, so none of the four patches can fold.
        val topX = orbit(t, 8.0, 0.70, .22f)
        val leftY = orbit(t, 9.0, 2.20, .21f)
        val rightY = orbit(t, 10.0, 4.10, .21f)
        val bottomX = orbit(t, 12.0, 5.30, .20f)
        val u = orbit(t, 6.0, 1.10, .34f)
        val v = orbit(t, 10.0, 3.40, .34f)
        point(0, 0f, 0f)
        point(1, topX, 0f)
        point(2, 1f, 0f)
        point(3, 0f, leftY)
        point(4, bilerp(topX, 1f, 0f, bottomX, u, v), bilerp(0f, rightY, leftY, 1f, u, v))
        point(5, 1f, rightY)
        point(6, 0f, 1f)
        point(7, bottomX, 1f)
        point(8, 1f, 1f)
        var index = 0
        for (y in 0..subdivisions) {
            val cy = (y / half).coerceAtMost(1)
            val v = (y - cy * half).toFloat() / half
            for (x in 0..subdivisions) {
                val cx = (x / half).coerceAtMost(1)
                val u = (x - cx * half).toFloat() / half
                val i = 2 * (cy * 3 + cx)
                vertices[index++] = bilerp(controls[i], controls[i + 2], controls[i + 6], controls[i + 8], u, v) * width
                vertices[index++] = bilerp(controls[i + 1], controls[i + 3], controls[i + 7], controls[i + 9], u, v) * height
            }
        }
    }

    private fun point(i: Int, x: Float, y: Float) {
        controls[i * 2] = x
        controls[i * 2 + 1] = y
    }
}

private fun orbit(t: Double, period: Double, phase: Double, amplitude: Float): Float =
    .5f + amplitude * cos(t * 2 * PI / period + phase).toFloat()
private fun ease(t: Float): Float = t * t * (3f - 2f * t)
private fun bilerp(a: Float, b: Float, c: Float, d: Float, u: Float, v: Float): Float =
    (a + (b - a) * u) * (1f - v) + (c + (d - c) * u) * v
private fun bilerpColor(a: Int, b: Int, c: Int, d: Int, u: Float, v: Float): Int {
    fun channel(shift: Int): Int = bilerp(
        ((a ushr shift) and 255).toFloat(), ((b ushr shift) and 255).toFloat(),
        ((c ushr shift) and 255).toFloat(), ((d ushr shift) and 255).toFloat(), u, v,
    ).roundToInt().coerceIn(0, 255)
    return 0xff000000.toInt() or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
}

/** More separation between the sampled artwork colors, preserving each swatch's hue.
 * The original artwork colors and Material seed are never modified. A truly uniform
 * cover stays uniform instead of inventing colors absent from the artwork.
 */
internal fun enhanceMeshPalette(palette: List<Int>): List<Int> {
    if (palette.isEmpty() || palette.all { it == palette.first() }) return palette
    val hsl = palette.map(::toHsl)
    val meanLightness = hsl.map { it.lightness }.average().toFloat()
    val lightnessRange = hsl.maxOf { it.lightness } - hsl.minOf { it.lightness }
    val contrast = if (lightnessRange > 0.0001f) (.42f / lightnessRange).coerceIn(1.08f, 2.8f) else 1f
    return hsl.map { color ->
        val lightness = (meanLightness + (color.lightness - meanLightness) * contrast).coerceIn(0f, 1f)
        val saturation = (color.saturation * 1.22f).coerceIn(0f, 1f)
        fromHsl(color.hue, saturation, lightness)
    }
}

private data class Hsl(val hue: Float, val saturation: Float, val lightness: Float)
private fun toHsl(argb: Int): Hsl {
    val r = ((argb ushr 16) and 255) / 255f
    val g = ((argb ushr 8) and 255) / 255f
    val b = (argb and 255) / 255f
    val max = maxOf(r, g, b)
    val min = minOf(r, g, b)
    val delta = max - min
    val lightness = (max + min) * .5f
    if (delta <= .00001f) return Hsl(0f, 0f, lightness)
    val saturation = delta / (1f - abs(2f * lightness - 1f))
    val hue = when (max) {
        r -> ((g - b) / delta + 6f) % 6f
        g -> (b - r) / delta + 2f
        else -> (r - g) / delta + 4f
    }
    return Hsl(hue, saturation, lightness)
}
private fun fromHsl(hue: Float, saturation: Float, lightness: Float): Int {
    val chroma = (1f - abs(2f * lightness - 1f)) * saturation
    val x = chroma * (1f - abs(hue % 2f - 1f))
    val m = lightness - chroma * .5f
    val (r, g, b) = when (hue.toInt().coerceIn(0, 5)) {
        0 -> Triple(chroma, x, 0f)
        1 -> Triple(x, chroma, 0f)
        2 -> Triple(0f, chroma, x)
        3 -> Triple(0f, x, chroma)
        4 -> Triple(x, 0f, chroma)
        else -> Triple(chroma, 0f, x)
    }
    fun channel(v: Float) = ((v + m) * 255f).roundToInt().coerceIn(0, 255)
    return 0xff000000.toInt() or (channel(r) shl 16) or (channel(g) shl 8) or channel(b)
}

/** Find the minimum scrim opacity giving at least 4.5:1 primary text contrast
 * against the actual tessellated palette. Evaluate once per cover/theme, not per frame.
 */
internal fun meshContrastScrim(vertexColors: IntArray, surface: Int, foreground: Int, minimum: Float = .44f): Float {
    fun channel(color: Int, shift: Int): Double = ((color ushr shift) and 255) / 255.0
    fun linear(v: Double): Double = if (v <= .04045) v / 12.92 else ((v + .055) / 1.055).pow(2.4)
    fun luminance(r: Double, g: Double, b: Double): Double = .2126 * linear(r) + .7152 * linear(g) + .0722 * linear(b)
    val sr = channel(surface, 16); val sg = channel(surface, 8); val sb = channel(surface, 0)
    val fr = channel(foreground, 16); val fg = channel(foreground, 8); val fb = channel(foreground, 0)
    val textAlpha = channel(foreground, 24)
    fun legible(alpha: Float): Boolean {
        for (argb in vertexColors) {
            val r = channel(argb, 16) * (1 - alpha.toDouble()) + sr * alpha
            val g = channel(argb, 8) * (1 - alpha.toDouble()) + sg * alpha
            val b = channel(argb, 0) * (1 - alpha.toDouble()) + sb * alpha
            val bg = luminance(r, g, b)
            val text = luminance(r * (1 - textAlpha) + fr * textAlpha,
                g * (1 - textAlpha) + fg * textAlpha, b * (1 - textAlpha) + fb * textAlpha)
            if ((maxOf(bg, text) + .05) / (minOf(bg, text) + .05) < 4.65) return false
        }
        return true
    }
    if (vertexColors.isEmpty() || legible(minimum)) return minimum
    var low = minimum
    var high = 1f
    repeat(9) {
        val mid = (low + high) * .5f
        if (legible(mid)) high = mid else low = mid
    }
    return high
}
