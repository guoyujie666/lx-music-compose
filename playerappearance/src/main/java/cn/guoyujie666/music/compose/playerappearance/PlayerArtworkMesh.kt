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
) {
    val white = remember { Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.WHITE) } }
    val paint = remember { Paint(Paint.FILTER_BITMAP_FLAG) }
    val scrim = remember(surface) {
        Brush.verticalGradient(
            0f to surface.copy(alpha = .78f),
            .2f to surface.copy(alpha = .69f),
            .5f to surface.copy(alpha = .66f),
            .8f to surface.copy(alpha = .71f),
            1f to surface.copy(alpha = .82f),
        )
    }
    Box(modifier.background(surface)) {
        Crossfade(palette, Modifier.matchParentSize(), animationSpec = tween(320), label = "artworkMesh") { colors ->
            if (colors != null && colors.size == 9) {
                val geometry = remember(colors) { ArtworkMeshGeometry(colors) }
                Canvas(Modifier.fillMaxSize().graphicsLayer { }) {
                    geometry.update(phaseNanos(), size.width, size.height)
                    drawIntoCanvas { canvas ->
                        canvas.nativeCanvas.drawBitmapMesh(
                            white, MESH_SUBDIVISIONS, MESH_SUBDIVISIONS,
                            geometry.vertices, 0, geometry.vertexColors, 0, paint,
                        )
                    }
                }
            }
        }
        Box(Modifier.matchParentSize().background(scrim))
    }
}
