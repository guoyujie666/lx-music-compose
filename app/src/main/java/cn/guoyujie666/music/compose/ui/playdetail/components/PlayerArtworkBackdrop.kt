package cn.guoyujie666.music.compose.ui.playdetail.components

import android.util.LruCache
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import cn.guoyujie666.music.compose.playerappearance.PLAYER_ARTWORK_SIZE
import cn.guoyujie666.music.compose.playerappearance.PlayerArtwork
import cn.guoyujie666.music.compose.playerappearance.PlayerArtworkBackdrop as SharedArtworkBackdrop
import cn.guoyujie666.music.compose.playerappearance.createPlayerArtwork
import cn.guoyujie666.music.compose.ui.theme.LocalThemeColors
import coil3.imageLoader
import coil3.memory.MemoryCache
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.size.Precision
import coil3.size.Scale
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

private val artworkCache by lazy { LruCache<MemoryCache.Key, PlayerArtwork>(16) }

internal val LocalBackgroundArtwork = compositionLocalOf<PlayerArtwork?> { null }

@Composable
internal fun pageSurfaceColor(): Color =
    if (LocalThemeColors.current.dynamicBackground) Color.Transparent else MaterialTheme.colorScheme.surface

// In shared mode the app root owns the background, independently of the moving entries.
@Composable
internal fun ArtworkPage(content: @Composable () -> Unit) {
    val colors = LocalThemeColors.current
    Box(Modifier.fillMaxSize()) {
        if (colors.dynamicBackground && !colors.shareBackground) {
            PlayerArtworkBackdrop(LocalBackgroundArtwork.current, Modifier.matchParentSize())
        }
        content()
    }
}

/** Use a single tiny Coil decode for both the Gaussian backdrop and the unblurred color sample. */
@Composable
internal fun rememberPlayerArtwork(cover: String?): PlayerArtwork? {
    val context = LocalContext.current
    var artwork by remember(context, cover) { mutableStateOf<PlayerArtwork?>(null) }
    LaunchedEffect(context, cover) {
        if (cover == null) return@LaunchedEffect
        val request = ImageRequest.Builder(context)
            .data(cover)
            .size(PLAYER_ARTWORK_SIZE)
            .scale(Scale.FIT)
            .precision(Precision.EXACT)
            .allowHardware(false)
            .build()
        val result = context.imageLoader.execute(request) as? SuccessResult ?: return@LaunchedEffect
        val cacheKey = result.memoryCacheKey
        artwork = cacheKey?.let(artworkCache::get) ?: withContext(Dispatchers.Default) {
            val coroutine = currentCoroutineContext()
            createPlayerArtwork(result.image.toBitmap()) { coroutine.ensureActive() }.also {
                if (cacheKey != null) artworkCache.put(cacheKey, it)
            }
        }
    }
    return artwork
}

@Composable
internal fun PlayerArtworkBackdrop(artwork: PlayerArtwork?, modifier: Modifier = Modifier) {
    SharedArtworkBackdrop(artwork, MaterialTheme.colorScheme.surface, modifier)
}
