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

    @Test fun compactWearMeshSharesFullMeshMotionAndColorsAtEverySharedVertex() {
        val full = ArtworkMeshGeometry(palette)
        val wear = ArtworkMeshGeometry(palette, 12)
        assertEquals(169, wear.vertexColors.size)
        for (phase in listOf(0L, 870_000_000L, 8_500_000_000L)) {
            wear.update(phase, 366f, 448f)
            full.update(phase, 366f, 448f)
            for (y in 0..12) for (x in 0..12) {
                val a = 13 * y + x
                val b = 25 * 2 * y + 2 * x
                assertEquals(full.vertexColors[b], wear.vertexColors[a])
                assertEquals(full.vertices[2*b], wear.vertices[2*a], 0.001f)
                assertEquals(full.vertices[2*b+1], wear.vertices[2*a+1], 0.001f)
            }
        }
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
            assertEquals(enhanceMeshPalette(palette)[y * 3 + x], mesh.vertexColors[y * half * n + x * half])
        }
        mesh.update(MESH_LOOP_NANOS, 300f, 500f)
        assertArrayEquals(start, mesh.vertices, 0f)
    }

    @Test fun gridCoversViewportWithoutInvertedTrianglesThroughoutCycle() {
        val mesh = ArtworkMeshGeometry(palette)
        val n = MESH_SUBDIVISIONS + 1
        val w = 300f
        val h = 500f
        for (tick in 0..3600) {
            mesh.update(tick * 100_000_000L, w, h)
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

    @Test fun meshPaletteEnhancementIncreasesLightnessSeparationWithoutInventingHue() {
        val shades = listOf(0xff333333.toInt(), 0xff444444.toInt(), 0xff555555.toInt())
        val enhanced = enhanceMeshPalette(shades)
        assertTrue((enhanced.last() and 255) - (enhanced.first() and 255) > 34)
        for (color in enhanced) {
            assertEquals(color and 255, (color ushr 8) and 255)
            assertEquals(color and 255, (color ushr 16) and 255)
        }
        val solid = List(9) { 0xff406080.toInt() }
        assertEquals(solid, enhanceMeshPalette(solid))
        val redBlue = listOf(0xff884444.toInt(), 0xff445588.toInt())
        val saturated = enhanceMeshPalette(redBlue)
        assertTrue(((saturated[0] ushr 16) and 255) > ((saturated[0] ushr 8) and 255))
        assertTrue((saturated[1] and 255) > ((saturated[1] ushr 16) and 255))
    }

    @Test fun meshContrastScrimOnlyDarkensOrLightensWhenPrimaryTextNeedsIt() {
        val black = 0xff000000.toInt()
        val white = 0xffffffff.toInt()
        assertEquals(.44f, meshContrastScrim(intArrayOf(black), black, white), .0001f)
        assertEquals(.44f, meshContrastScrim(intArrayOf(white), white, black), .0001f)
        val darkScrim = meshContrastScrim(intArrayOf(white), black, white)
        assertTrue(darkScrim > .50f && darkScrim < .60f)
        val lightScrim = meshContrastScrim(intArrayOf(black), white, black)
        assertTrue(lightScrim >= .44f && lightScrim < .50f)
    }

}
