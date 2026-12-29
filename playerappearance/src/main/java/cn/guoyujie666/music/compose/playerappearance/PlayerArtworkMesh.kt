package cn.guoyujie666.music.compose.playerappearance

import android.graphics.Bitmap
import android.graphics.Paint
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.nativeCanvas

/** Uses bitmap-mesh vertex color modulation (hardware supported on Android API 18+).
 * A tiny white texture lets the supplied vertex colors determine the actual gradient.
 */
@Composable
fun PlayerArtworkMesh(
    palette: List<Int>?,
    surface: Color,
    phaseNanos: () -> Long,
    modifier: Modifier = Modifier,
    foreground: Color = if (surface.luminance() < .5f) Color.White else Color.Black,
    compact: Boolean = false,
) {
    val white = remember { Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.WHITE) } }
    val paint = remember { Paint(Paint.FILTER_BITMAP_FLAG) }
    val mesh = remember(palette, compact) { palette?.takeIf { it.size == 9 }?.let {
        ArtworkMeshGeometry(it, if (compact) 12 else MESH_SUBDIVISIONS)
    } }
    // Unlike the default album blur, use only a neutral black/white scrim here.
    // A color-picked surface would otherwise mask the palette and moving gradients.
    val neutral = if (surface.luminance() < .5f) Color.Black else Color.White
    Box(modifier.background(surface)) {
        Crossfade(mesh, Modifier.matchParentSize(), animationSpec = tween(320), label = "artworkMesh") { geometry ->
            if (geometry != null) {
                val scrim = remember(geometry, neutral, foreground) {
                    val floor = meshContrastScrim(geometry.vertexColors, neutral.toArgb(), foreground.toArgb())
                    Brush.verticalGradient(
                        0f to neutral.copy(alpha = maxOf(.72f, floor)),
                        .2f to neutral.copy(alpha = maxOf(.49f, floor)),
                        .5f to neutral.copy(alpha = maxOf(.44f, floor)),
                        .8f to neutral.copy(alpha = maxOf(.52f, floor)),
                        1f to neutral.copy(alpha = maxOf(.76f, floor)),
                    )
                }
                Box(Modifier.fillMaxSize()) {
                    Canvas(Modifier.fillMaxSize().graphicsLayer { }) {
                        geometry.update(phaseNanos(), size.width, size.height)
                        drawIntoCanvas { canvas ->
                            canvas.nativeCanvas.drawBitmapMesh(
                                white, geometry.subdivisions, geometry.subdivisions,
                                geometry.vertices, 0, geometry.vertexColors, 0, paint,
                            )
                        }
                    }
                    Box(Modifier.matchParentSize().background(scrim))
                }
            }
        }
    }
}
