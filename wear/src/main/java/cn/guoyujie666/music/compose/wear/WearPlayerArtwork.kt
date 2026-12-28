package cn.guoyujie666.music.compose.wear

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.CancellationSignal
import android.util.LruCache
import android.util.Size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.MaterialTheme
import cn.guoyujie666.music.compose.playerappearance.LxFallbackThemeSeed
import cn.guoyujie666.music.compose.playerappearance.PLAYER_ARTWORK_SIZE
import cn.guoyujie666.music.compose.playerappearance.PlayerArtwork
import cn.guoyujie666.music.compose.playerappearance.PlayerArtworkBackdrop
import cn.guoyujie666.music.compose.playerappearance.createPlayerArtwork
import cn.guoyujie666.music.compose.playerappearance.lxMaterialScheme
import cn.guoyujie666.music.compose.playerappearance.lxSystemThemeSeed
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.size.Precision
import coil3.size.Scale
import coil3.toBitmap
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

private const val TRACK_THUMBNAIL_SIZE = 96
// With the full backdrop scrim (at least 81% surface), even white artwork stays
// below 0.08 relative luminance. Scale in linear RGB to preserve the tint.
private const val MAX_DARK_SURFACE_LUMINANCE = 0.016f

private fun Color.limitDarkSurface(): Color {
    val brightness = luminance()
    if (brightness <= MAX_DARK_SURFACE_LUMINANCE) return this
    val scale = MAX_DARK_SURFACE_LUMINANCE / brightness
    val linear = convert(ColorSpaces.LinearSrgb)
    return linear.copy(red = linear.red * scale, green = linear.green * scale, blue = linear.blue * scale)
        .convert(ColorSpaces.Srgb)
}

private val watchArtworkCache by lazy { LruCache<String, PlayerArtwork>(6) }
// Bound resident bytes too: gallery covers are larger than queue-row thumbnails.
private val watchThumbnailCache by lazy {
    object : LruCache<String, ImageBitmap>(4 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap) =
            ((value.asAndroidBitmap().allocationByteCount.toLong() + 1023L) / 1024L).coerceAtLeast(1).toInt()
    }
}

/** Optional preview/test hook to inject deterministic track covers and thumbnails without disk/network I/O. */
internal val LocalWearArtworkOverride = staticCompositionLocalOf<(String?) -> ImageBitmap?> { { null } }

internal data class WearPlayerAppearance(
    val artwork: PlayerArtwork?,
    val colors: ColorScheme,
    val backdropSurface: Color,
)

// Resolve once per pager so both pages use the same decoded cover during a swipe.
@Composable
internal fun rememberWearPlayerAppearance(
    playback: WearPlaybackState,
    coverColorsEnabled: Boolean = true,
    darkTheme: Boolean = MaterialTheme.colorScheme.background.luminance() < 0.5f,
    preview: ImageBitmap? = null,
): WearPlayerAppearance {
    val artwork = rememberWearPlayerArtwork(
        playback.currentTrack?.artworkUri ?: playback.currentMediaId?.takeIf(::isLocalAudioReference), preview,
    )
    val seed = artwork?.seed?.takeIf { coverColorsEnabled }
    val colors = rememberWearPlayerColors(seed, darkTheme)
    return remember(artwork, colors, darkTheme) {
        // Preserve the actual cover hue. The extracted seed still colors controls/text.
        val scrim = if (artwork == null) colors.background else if (darkTheme) Color.Black else Color.White
        WearPlayerAppearance(artwork, colors, scrim)
    }
}

@Composable
internal fun WearPlayerBackdrop(appearance: WearPlayerAppearance, modifier: Modifier) {
    PlayerArtworkBackdrop(
        artwork = appearance.artwork, surface = appearance.backdropSurface, modifier = modifier,
        scrimStrength = if (appearance.backdropSurface == Color.Black) .90f else .80f,
    )
}

/** Reuses the already-decoded gallery card off the UI thread; no URL round trip. */
internal suspend fun prewarmWearCoverBackdrop(reference: String?, bitmap: ImageBitmap) {
    val key = onlineCoverUrl(reference) ?: reference?.takeIf(::isLocalAudioReference) ?: return
    if (watchArtworkCache.get(key) != null) return
    val appearance = withContext(Dispatchers.Default) {
        val coroutine = currentCoroutineContext()
        createPlayerArtwork(bitmap.asAndroidBitmap(), blurSigma = 4f) { coroutine.ensureActive() }
    }
    watchArtworkCache.put(key, appearance)
}

@Composable
private fun rememberWearPlayerArtwork(artworkUri: String?, preview: ImageBitmap? = null): PlayerArtwork? {
    val override = LocalWearArtworkOverride.current(artworkUri)
    if (override != null) return remember(override) { createPlayerArtwork(override.asAndroidBitmap(), blurSigma = 4f) }
    val context = LocalContext.current
    val key = remember(artworkUri) { onlineCoverUrl(artworkUri) ?: artworkUri?.takeIf(::isLocalAudioReference) }
    val cached = remember(context, key, preview) { key?.let(watchArtworkCache::get) }
    var artwork by remember(context, key, preview) {
        mutableStateOf(cached ?: preview?.let { PlayerArtwork(it, null) })
    }
    LaunchedEffect(context, key, preview) {
        if (cached != null) return@LaunchedEffect
        if (preview != null) {
            val prepared = withContext(Dispatchers.Default) {
                val coroutine = currentCoroutineContext()
                createPlayerArtwork(preview.asAndroidBitmap(), blurSigma = 4f) { coroutine.ensureActive() }
            }
            key?.let { watchArtworkCache.put(it, prepared) }
            artwork = prepared
            return@LaunchedEffect
        }
        if (key == null) return@LaunchedEffect
        artwork = withContext(Dispatchers.IO) {
            val local = isLocalAudioReference(key)
            val original = loadWearCover(context, key, PLAYER_ARTWORK_SIZE) ?: return@withContext null
            try {
                withContext(Dispatchers.Default) {
                    val coroutine = currentCoroutineContext()
                    createPlayerArtwork(original, blurSigma = 4f) { coroutine.ensureActive() }
                }
            } finally {
                if (local) original.recycle() // Coil retains ownership of its decoded images.
            }
        }?.also { watchArtworkCache.put(key, it) }
    }
    return artwork
}

@Composable
internal fun rememberWearTrackThumbnail(artworkUri: String?, targetSize: Int = TRACK_THUMBNAIL_SIZE): ImageBitmap? {
    val override = LocalWearArtworkOverride.current(artworkUri)
    if (override != null) return override
    val context = LocalContext.current
    val isLocalMedia = artworkUri != null && isLocalAudioReference(artworkUri)
    val cacheKey = remember(artworkUri, targetSize) { "$targetSize:$artworkUri" }
    var thumbnail by remember(context, cacheKey) {
        mutableStateOf(if (isLocalMedia) watchThumbnailCache.get(cacheKey) else null)
    }
    LaunchedEffect(context, cacheKey, isLocalMedia) {
        if (!isLocalMedia || thumbnail != null) return@LaunchedEffect
        val uri = localAudioUri(artworkUri)
        thumbnail = withContext(Dispatchers.IO) {
            loadLocalCover(context, uri, targetSize)?.asImageBitmap()
        }?.also { watchThumbnailCache.put(cacheKey, it) }
    }
    return thumbnail
}

internal fun localAudioUri(path: String): Uri = if (path.startsWith('/')) Uri.fromFile(File(path)) else Uri.parse(path)

private suspend fun loadWearCover(context: Context, key: String, size: Int): Bitmap? {
    if (isLocalAudioReference(key)) return loadLocalCover(context, localAudioUri(key), size)
    val request = ImageRequest.Builder(context).data(key).size(size)
        .scale(Scale.FIT).precision(Precision.EXACT).allowHardware(false).build()
    val result = context.imageLoader.execute(request) as? SuccessResult ?: return null
    return result.image.toBitmap()
}

internal suspend fun loadWearArtworkJpeg(context: Context, key: String, size: Int): ByteArray? =
    withContext(Dispatchers.IO) {
        val original = loadWearCover(context, key, size) ?: return@withContext null
        val scale = size.toFloat() / maxOf(original.width, original.height)
        val image = if (scale >= 1f) original else Bitmap.createScaledBitmap(
            original, (original.width * scale).toInt().coerceAtLeast(1),
            (original.height * scale).toInt().coerceAtLeast(1), true,
        )
        try {
            val bytes = java.io.ByteArrayOutputStream()
            if (image.compress(Bitmap.CompressFormat.JPEG, 86, bytes)) bytes.toByteArray() else null
        } finally {
            if (image !== original) image.recycle()
            if (isLocalAudioReference(key)) original.recycle()
        }
    }

private fun loadLocalCover(context: Context, uri: Uri, targetSize: Int): Bitmap? {
    val embedded = runCatching {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            retriever.embeddedPicture
        } finally {
            retriever.release()
        }
    }.getOrNull()
    if (embedded != null) decodeSmallCover(embedded, targetSize)?.let { return it }
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
    return runCatching {
        context.contentResolver.loadThumbnail(uri, Size(targetSize, targetSize), CancellationSignal())
    }.getOrNull()?.let { bitmap ->
        if (bitmap.config != Bitmap.Config.HARDWARE) bitmap
        else try { bitmap.copy(Bitmap.Config.ARGB_8888, false) } finally { bitmap.recycle() }
    }
}

private fun decodeSmallCover(bytes: ByteArray, targetSize: Int): Bitmap? {
    if (bytes.isEmpty() || bytes.size > 8 * 1024 * 1024) return null
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    val width = options.outWidth
    val height = options.outHeight
    if (width <= 0 || height <= 0) return null
    var sample = 1
    while (maxOf(width, height) / sample > targetSize * 2) sample *= 2
    options.inJustDecodeBounds = false
    options.inSampleSize = sample
    options.inPreferredConfig = Bitmap.Config.ARGB_8888
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
}

@Composable
internal fun rememberWearPlayerColors(artworkSeed: Int?, darkTheme: Boolean): ColorScheme {
    val base = MaterialTheme.colorScheme
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val systemSeed = remember(context, configuration) {
        runCatching { lxSystemThemeSeed(context) }.getOrDefault(LxFallbackThemeSeed)
    }
    return remember(base, artworkSeed, systemSeed, darkTheme) {
        val colors = lxMaterialScheme(artworkSeed ?: systemSeed, darkTheme)
        val surface = Color(colors.surface)
        base.copy(
            primary = Color(colors.primary),
            primaryDim = Color(if (darkTheme) colors.primaryFixedDim else colors.primary),
            onPrimary = Color(colors.onPrimary),
            primaryContainer = Color(colors.primaryContainer),
            onPrimaryContainer = Color(colors.onPrimaryContainer),
            secondary = Color(colors.secondary),
            secondaryDim = Color(if (darkTheme) colors.secondaryFixedDim else colors.secondary),
            onSecondary = Color(colors.onSecondary),
            secondaryContainer = Color(colors.secondaryContainer),
            onSecondaryContainer = Color(colors.onSecondaryContainer),
            tertiary = Color(colors.tertiary),
            tertiaryDim = Color(if (darkTheme) colors.tertiaryFixedDim else colors.tertiary),
            onTertiary = Color(colors.onTertiary),
            tertiaryContainer = Color(colors.tertiaryContainer),
            onTertiaryContainer = Color(colors.onTertiaryContainer),
            background = if (darkTheme) surface.limitDarkSurface() else surface,
            onBackground = Color(colors.onSurface),
            surfaceContainer = Color(colors.surfaceContainer),
            surfaceContainerLow = Color(colors.surfaceContainerLow),
            surfaceContainerHigh = Color(colors.surfaceContainerHigh),
            onSurface = Color(colors.onSurface),
            onSurfaceVariant = Color(colors.onSurfaceVariant),
            outline = Color(colors.outline),
            outlineVariant = Color(colors.outlineVariant),
            error = Color(colors.error),
            errorDim = Color(colors.error),
            errorContainer = Color(colors.errorContainer),
            onError = Color(colors.onError),
            onErrorContainer = Color(colors.onErrorContainer),
        )
    }
}
