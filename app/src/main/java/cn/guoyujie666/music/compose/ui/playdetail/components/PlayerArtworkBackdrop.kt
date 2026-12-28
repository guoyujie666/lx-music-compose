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
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import cn.guoyujie666.music.compose.playerappearance.PLAYER_ARTWORK_SIZE
import cn.guoyujie666.music.compose.playerappearance.PlayerArtwork
import cn.guoyujie666.music.compose.playerappearance.PlayerArtworkBackdrop as SharedArtworkBackdrop
import cn.guoyujie666.music.compose.playerappearance.PlayerArtworkMesh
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.collectLatest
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

// Leave the global dynamic/shared background unchanged. On the player itself,
// let more of the already-blurred cover show through without changing its seed.
internal const val PLAYER_PAGE_SCRIM_STRENGTH = 0.85f

@Composable
internal fun PlayerArtworkBackdrop(
    artwork: PlayerArtwork?,
    modifier: Modifier = Modifier,
    scrimStrength: Float = 1f,
) {
    SharedArtworkBackdrop(artwork, MaterialTheme.colorScheme.surface, modifier, scrimStrength)
}

/** Only the mesh drawing observes the phase. No player/pager/lyric recomposition per frame. */
@Composable
internal fun AnimatedPlayerArtworkMesh(
    artwork: PlayerArtwork?,
    coverKey: String?,
    playing: Boolean,
    visible: Boolean,
    actuallyPlaying: () -> Boolean,
    modifier: Modifier = Modifier,
) {
    val phase = remember { mutableLongStateOf(0L) }
    val owner = LocalLifecycleOwner.current
    val latestActuallyPlaying = rememberUpdatedState(actuallyPlaying)
    // A short asynchronous image decode should crossfade directly to the next
    // palette, not flash through the empty surface. A missing/failed cover still
    // falls back to the theme surface; palette extraction for controls is unchanged.
    var palette by remember { mutableStateOf(artwork?.meshColors) }
    LaunchedEffect(coverKey, artwork) {
        val next = artwork?.meshColors
        if (coverKey != null && artwork == null && palette != null) delay(400L)
        palette = next
    }
    val hasPalette = palette != null
    LaunchedEffect(owner, playing, visible, hasPalette) {
        if (!playing || !visible || !hasPalette) return@LaunchedEffect
        val motionScale = currentCoroutineContext()[MotionDurationScale]
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            // Respect system reduced/disabled animations, and preserve the phase on pause.
            snapshotFlow { motionScale?.scaleFactor ?: 1f }.collectLatest { scale ->
                if (scale <= 0f) return@collectLatest
                var previous = 0L
                var pending = 0L
                while (isActive) {
                    withFrameNanos { now ->
                        if (previous != 0L && latestActuallyPlaying.value()) {
                            pending += (now - previous).coerceIn(0L, 100_000_000L)
                            // ~60 updates/s even on 120Hz devices; no accumulated hidden time.
                            if (pending >= 15_000_000L) {
                                phase.longValue += (pending.toDouble() / scale).toLong()
                                pending = 0L
                            }
                        } else {
                            pending = 0L
                        }
                        previous = now
                    }
                }
            }
        }
    }
    val readPhase = remember(phase) { { phase.longValue } }
    PlayerArtworkMesh(palette, MaterialTheme.colorScheme.surface, readPhase, modifier, MaterialTheme.colorScheme.onSurface)
}
