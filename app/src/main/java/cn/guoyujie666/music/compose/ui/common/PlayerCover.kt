package cn.guoyujie666.music.compose.ui.common

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import cn.guoyujie666.music.compose.ui.navigation.sharedPlayerCover
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import coil3.request.crossfade

internal val MaxPlayerCoverSize = 448.dp
internal data class PlayerCoverImage(val url: String, val painter: Painter)
internal val LocalPlayerCover = compositionLocalOf<PlayerCoverImage?> { null }

// Keep one painter above both destinations so navigation never restarts Coil.
@Composable
internal fun rememberPlayerCover(url: String?): PlayerCoverImage? {
    if (url == null) return null
    val context = LocalContext.current
    val maxSide = with(LocalDensity.current) { MaxPlayerCoverSize.roundToPx() }
    val window = LocalWindowInfo.current.containerSize
    val side = minOf(window.width, window.height, maxSide).takeIf { it > 0 } ?: maxSide
    return key(url) {
        val request = remember(context, side) {
            ImageRequest.Builder(context).data(url).size(side).crossfade(false).build()
        }
        val painter = rememberAsyncImagePainter(request, contentScale = ContentScale.Crop)
        remember(painter) { PlayerCoverImage(url, painter) }
    }
}

@Composable
internal fun PlayerCover(
    modifier: Modifier,
    expanded: Boolean = false,
    shared: Boolean = true,
    contentDescription: String? = null,
) {
    PlayerCoverContent(
        modifier.sharedPlayerCover(enabled = shared, expanded = expanded),
        expanded = expanded,
        contentDescription = contentDescription,
    )
}

@Composable
internal fun PlayerCoverContent(modifier: Modifier, expanded: Boolean, contentDescription: String?) {
    val cover = LocalPlayerCover.current
    val colors = MaterialTheme.colorScheme
    Box(
        modifier.background(if (expanded) colors.surfaceContainerHigh else colors.secondaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Rounded.MusicNote, contentDescription = null,
            modifier = Modifier.size(if (expanded) 64.dp else 24.dp),
            tint = if (expanded) colors.onSurfaceVariant else colors.onSecondaryContainer,
        )
        if (cover != null) {
            Image(cover.painter, contentDescription, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        }
    }
}
