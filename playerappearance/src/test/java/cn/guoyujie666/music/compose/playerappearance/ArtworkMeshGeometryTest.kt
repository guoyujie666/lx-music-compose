package cn.guoyujie666.music.compose.playerappearance

import org.junit.Assert.*
import org.junit.Test

class ArtworkMeshGeometryTest {
    private val palette = List(9) { 0xff000000.toInt() or ((it * 23) shl 16) or (it * 17) }

    @Test fun samplesNineRegionsAndIgnoresTransparentPadding() {
        val pixels = IntArray(36) { i -> palette[(i / 6 / 2) * 3 + (i % 6 / 2)] }
        assertEquals(palette, sampleMeshColors(pixels, 6, 6))
        pixels[0] = 0x0000ff00
        assertEquals(palette, sampleMeshColors(pixels, 6, 6))
        assertNull(sampleMeshColors(IntArray(36), 6, 6))
    }

    @Test fun preservesCornersAndPaletteAtAllNineControls() {
        val mesh = ArtworkMeshGeometry(palette)
        val n = MESH_SUBDIVISIONS + 1
        val half = MESH_SUBDIVISIONS / 2
        fun offset(x: Int, y: Int) = (y * n + x) * 2
        mesh.update(0, 300f, 500f)
        val start = mesh.vertices.copyOf()
        mesh.update(5_000_000_000L, 300f, 500f)
        val end = mesh.vertices
        for (y in listOf(0, n - 1)) for (x in listOf(0, n - 1)) {
            assertEquals(start[offset(x, y)], end[offset(x, y)], 0f)
            assertEquals(start[offset(x, y) + 1], end[offset(x, y) + 1], 0f)
        }
        assertNotEquals(start[offset(half, half)], end[offset(half, half)])
        assertNotEquals(start[offset(half, 0)], end[offset(half, 0)])
        for (y in 0..2) for (x in 0..2) {
            assertEquals(palette[y * 3 + x], mesh.vertexColors[y * half * n + x * half])
        }
        mesh.update(MESH_LOOP_NANOS, 300f, 500f)
        assertArrayEquals(start, mesh.vertices, 0f)
    }

    @Test fun gridCoversViewportWithoutInvertedTrianglesThroughoutCycle() {
        val mesh = ArtworkMeshGeometry(palette)
        val n = MESH_SUBDIVISIONS + 1
        val w = 300f
        val h = 500f
        for (second in 0..360) {
            mesh.update(second * 1_000_000_000L, w, h)
            val v = mesh.vertices
            for (x in 0 until n) {
                assertEquals(0f, v[2 * x + 1], 0f)
                assertEquals(h, v[2 * ((n - 1) * n + x) + 1], 0f)
            }
            for (y in 0 until n) {
                assertEquals(0f, v[2 * y * n], 0f)
                assertEquals(w, v[2 * (y * n + n - 1)], 0f)
            }
            fun cross(a: Int, b: Int, c: Int): Float =
                (v[b * 2] - v[a * 2]) * (v[c * 2 + 1] - v[a * 2 + 1]) -
                    (v[b * 2 + 1] - v[a * 2 + 1]) * (v[c * 2] - v[a * 2])
            for (y in 0 until n - 1) for (x in 0 until n - 1) {
                val a = y * n + x
                val b = a + 1
                val c = a + n
                val d = c + 1
                assertTrue(cross(a, b, c) > 0f)
                assertTrue(cross(b, d, c) > 0f)
            }
        }
    }
}
