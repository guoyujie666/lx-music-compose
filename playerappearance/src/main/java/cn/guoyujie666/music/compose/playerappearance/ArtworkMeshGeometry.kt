package cn.guoyujie666.music.compose.playerappearance

import kotlin.math.PI
import kotlin.math.cos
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
internal class ArtworkMeshGeometry(palette: List<Int>) {
    private val axisSize = MESH_SUBDIVISIONS + 1
    private val half = MESH_SUBDIVISIONS / 2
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
        bilerpColor(palette[i], palette[i + 1], palette[i + 3], palette[i + 4], u, v)
    }

    fun update(phaseNanos: Long, width: Float, height: Float) {
        val t = (phaseNanos % MESH_LOOP_NANOS).toDouble() / 1_000_000_000.0
        // Four corners fixed, four edge midpoints move along their edges, center
        // moves in two dimensions; bounded motion prevents folded patches or holes.
        point(0, 0f, 0f)
        point(1, orbit(t, 15.0, 0.70, .16f), 0f)
        point(2, 1f, 0f)
        point(3, 0f, orbit(t, 18.0, 2.20, .15f))
        point(4, orbit(t, 12.0, 1.10, .15f), orbit(t, 18.0, 3.40, .14f))
        point(5, 1f, orbit(t, 20.0, 4.10, .16f))
        point(6, 0f, 1f)
        point(7, orbit(t, 24.0, 5.30, .13f), 1f)
        point(8, 1f, 1f)
        var index = 0
        for (y in 0..MESH_SUBDIVISIONS) {
            val cy = (y / half).coerceAtMost(1)
            val v = (y - cy * half).toFloat() / half
            for (x in 0..MESH_SUBDIVISIONS) {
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
