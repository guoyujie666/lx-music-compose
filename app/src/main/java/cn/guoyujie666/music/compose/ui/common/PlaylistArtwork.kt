package cn.guoyujie666.music.compose.ui.common

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import cn.guoyujie666.music.compose.ui.i18n.t
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade

@Composable
internal fun PlaylistArtwork(url: String?, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val image = remember(context, url) {
        url?.takeIf(String::isNotBlank)?.let { ImageRequest.Builder(context).data(it).crossfade(true).build() }
    }
    val colors = MaterialTheme.colorScheme
    Surface(modifier = modifier, color = colors.secondaryContainer, contentColor = colors.onSecondaryContainer) {
        Box(contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Rounded.QueueMusic, null, Modifier.size(36.dp))
            if (image != null) {
                AsyncImage(model = image, contentDescription = null, modifier = Modifier.matchParentSize(), contentScale = ContentScale.Crop)
            }
        }
    }
}

@Composable
internal fun playlistPlayCount(count: Long): String = when {
    count >= 100_000_000L -> t("playlist_count_yi", "n" to "%.1f".format(count / 100_000_000.0))
    count >= 10_000L -> t("playlist_count_wan", "n" to "%.1f".format(count / 10_000.0))
    else -> "$count"
}
