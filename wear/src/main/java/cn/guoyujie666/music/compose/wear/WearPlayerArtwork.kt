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
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.foundation.LocalReduceMotion
import cn.guoyujie666.music.compose.core.model.PlayerBackgroundMode
import cn.guoyujie666.music.compose.playerappearance.FluidArtworkBackdrop
import cn.guoyujie666.music.compose.playerappearance.LxColorVariant
import cn.guoyujie666.music.compose.playerappearance.LxFallbackThemeSeed
import cn.guoyujie666.music.compose.playerappearance.PLAYER_ARTWORK_SIZE
import cn.guoyujie666.music.compose.playerappearance.PlayerArtwork
import cn.guoyujie666.music.compose.playerappearance.PlayerArtworkBackdrop
import cn.guoyujie666.music.compose.playerappearance.createPlayerArtwork
import cn.guoyujie666.music.compose.playerappearance.lxAdaptiveColorVariant
import cn.guoyujie666.music.compose.playerappearance.lxMaterialScheme
import cn.guoyujie666.music.compose.playerappearance.lxSystemThemeSeed
import cn.guoyujie666.music.compose.playerappearance.staticBlurStrengthToSigma
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.size.Precision
import coil3.size.Scale
import coil3.toBitmap
import com.materialkolor.hct.Hct
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

private const val TRACK_THUMBNAIL_SIZE = 96
// With the full backdrop scrim (at least 81% surface), even white artwork stays
// below 0.08 relative luminance. Scale in linear RGB to preserve the tint.
private const val MAX_DARK_SURFACE_LUMINANCE = 0.014f

private fun Color.limitDarkSurface(): Color {
    val brightness = luminance()
    if (brightness <= MAX_DARK_SURFACE_LUMINANCE) return this
    val scale = MAX_DARK_SURFACE_LUMINANCE / brightness
    val linear = convert(ColorSpaces.LinearSrgb)
    return linear.copy(red = linear.red * scale, green = linear.green * scale, blue = linear.blue * scale)
        .convert(ColorSpaces.Srgb)
}

/**
 * Ensures dark-mode Wear capsules and list cards always maintain crisp perceptual separation
 * from the deep OLED background, even when dynamic cover colors are dark burgundy, navy, or neutral.
 */
internal fun elevateWearDarkContainer(
    argb: Int,
    minTone: Double,
    maxChroma: Double,
    alpha: Float,
): Color {
    val hct = Hct.fromInt(argb)
    val tone = hct.tone.coerceAtLeast(minTone)
    val chroma = hct.chroma.coerceAtMost(maxChroma)
    return Color(Hct.from(hct.hue, chroma, tone).toInt()).copy(alpha = alpha)
}

private val watchArtworkCache by lazy { LruCache<String, PlayerArtwork>(6) }
private val watchSeedCache by lazy { LruCache<String, Int>(24) }
private val watchThumbnailCache by lazy { LruCache<String, ImageBitmap>(48) }
private const val THEME_SEED_PREFS = "wear_theme_seed_cache"
private const val KEY_LAST_COVER_SEED = "last_cover_seed"

internal fun readPersistedCoverSeed(context: Context): Int? {
    val prefs = context.getSharedPreferences(THEME_SEED_PREFS, Context.MODE_PRIVATE)
    return if (prefs.contains(KEY_LAST_COVER_SEED)) prefs.getInt(KEY_LAST_COVER_SEED, 0) else null
}

internal fun savePersistedCoverSeed(context: Context, seed: Int) {
    val prefs = context.getSharedPreferences(THEME_SEED_PREFS, Context.MODE_PRIVATE)
    if (!prefs.contains(KEY_LAST_COVER_SEED) || prefs.getInt(KEY_LAST_COVER_SEED, 0) != seed) {
        prefs.edit().putInt(KEY_LAST_COVER_SEED, seed).apply()
    }
}

internal fun resolveStableThemeSeed(
    extractedSeed: Int?,
    persistedSeed: Int?,
    isPlaybackReady: Boolean,
    hasCurrentTrack: Boolean,
    coverColorsEnabled: Boolean,
): Int? {
    if (!coverColorsEnabled) return null
    return extractedSeed ?: persistedSeed?.takeIf { !isPlaybackReady || hasCurrentTrack }
}

/** Optional preview/test hook to inject deterministic track covers and thumbnails without disk/network I/O. */
internal val LocalWearArtworkOverride = staticCompositionLocalOf<(String?) -> ImageBitmap?> { { null } }

internal data class WearPlayerAppearance(
    val artwork: PlayerArtwork?,
    val colors: ColorScheme,
    val playerSurface: Color,
    val backgroundMode: PlayerBackgroundMode = PlayerBackgroundMode.FluidAgsl,
    val staticBlurStrength: Float = 0.5f,
    val isPlaying: Boolean = false,
    val transitionDirection: Float = 1f,
    val hasCoverSeed: Boolean = false,
)

// Resolve once per pager so both pages use the same decoded cover during a swipe.
@Composable
internal fun rememberWearPlayerAppearance(
    playback: WearPlaybackState,
    coverColorsEnabled: Boolean = true,
    darkTheme: Boolean = MaterialTheme.colorScheme.background.luminance() < 0.5f,
    backgroundMode: PlayerBackgroundMode = PlayerBackgroundMode.FluidAgsl,
    staticBlurStrength: Float = 0.5f,
): WearPlayerAppearance {
    val blurSigma = remember(backgroundMode, staticBlurStrength) {
        if (backgroundMode == PlayerBackgroundMode.StaticBlur) {
            staticBlurStrengthToSigma(staticBlurStrength, maxSigma = 12f)
        } else {
            4f
        }
    }
    val context = LocalContext.current
    val persistedSeed = remember(context) { readPersistedCoverSeed(context) }
    val artwork = rememberWearPlayerArtwork(
        artworkUri = playback.currentTrack?.artworkUri ?: playback.currentMediaId?.takeIf(::isLocalAudioReference),
        blurSigma = blurSigma,
    )
    val artworkKey = remember(playback.currentTrack?.artworkUri, playback.currentMediaId) {
        val uri = playback.currentTrack?.artworkUri ?: playback.currentMediaId?.takeIf(::isLocalAudioReference)
        onlineCoverUrl(uri) ?: uri?.takeIf(::isLocalAudioReference)
    }
    var lastIndex by remember { mutableStateOf(playback.currentQueueIndex) }
    var direction by remember { mutableStateOf(1f) }
    val currentIdx = playback.currentQueueIndex
    if (currentIdx != null && currentIdx != lastIndex) {
        val prev = lastIndex
        direction = if (prev != null && currentIdx < prev) -1f else 1f
        lastIndex = currentIdx
    }
    val extractedSeed = artwork?.seed ?: artworkKey?.let(watchSeedCache::get)
    LaunchedEffect(context, extractedSeed) {
        if (extractedSeed != null) {
            savePersistedCoverSeed(context, extractedSeed)
        }
    }
    val seed = resolveStableThemeSeed(
        extractedSeed = extractedSeed,
        persistedSeed = persistedSeed,
        isPlaybackReady = playback.isReady,
        hasCurrentTrack = playback.currentTrack != null,
        coverColorsEnabled = coverColorsEnabled,
    )
    val colors = rememberWearPlayerColors(seed, darkTheme)
    return remember(artwork, colors, seed, darkTheme, backgroundMode, staticBlurStrength, playback.isPlaying, direction) {
        val surface = seed?.let { lerp(colors.background, Color(it), if (darkTheme) 0.32f else 0.14f) }
            ?: colors.background
        WearPlayerAppearance(
            artwork = artwork,
            colors = colors,
            playerSurface = if (darkTheme) surface.limitDarkSurface() else surface,
            backgroundMode = backgroundMode,
            staticBlurStrength = staticBlurStrength,
            isPlaying = playback.isPlaying,
            transitionDirection = direction,
            hasCoverSeed = seed != null,
        )
    }
}

@Composable
internal fun WearPlayerBackdrop(
    appearance: WearPlayerAppearance,
    modifier: Modifier,
    lyrics: Boolean = false,
    paused: Boolean = false,
) {
    // Use the palette surface without the extra seed tint behind small lyric text.
    val surface = if (lyrics) appearance.colors.background else appearance.playerSurface
    if (appearance.backgroundMode == PlayerBackgroundMode.FluidAgsl) {
        FluidArtworkBackdrop(
            artwork = appearance.artwork,
            surface = surface,
            modifier = modifier,
            isPlaying = appearance.isPlaying,
            lyricsMode = lyrics,
            reduceMotion = LocalReduceMotion.current,
            transitionDirection = appearance.transitionDirection,
            paused = paused,
            enableTouchRipple = false,
        )
    } else {
        // Lower blur lets the crisp cover show slightly clearer while preserving foreground contrast.
        val scrimStrength = if (lyrics) 1.0f else (0.68f + appearance.staticBlurStrength.coerceIn(0f, 1f) * 0.28f)
        PlayerArtworkBackdrop(
            artwork = appearance.artwork,
            surface = surface,
            modifier = modifier,
            scrimStrength = scrimStrength,
        )
    }
}

@Composable
private fun rememberWearPlayerArtwork(artworkUri: String?, blurSigma: Float = 4f): PlayerArtwork? {
    val override = LocalWearArtworkOverride.current(artworkUri)
    if (override != null) return remember(override, blurSigma) { createPlayerArtwork(override.asAndroidBitmap(), blurSigma = blurSigma) }
    val context = LocalContext.current
    val key = remember(artworkUri) { onlineCoverUrl(artworkUri) ?: artworkUri?.takeIf(::isLocalAudioReference) }
    val blurBucket = (blurSigma * 2f).toInt()
    val cacheKey = remember(key, blurBucket) { key?.let { "$it#$blurBucket" } }
    // Key state only by track `key` (not `blurBucket`) so adjusting static blur strength
    // keeps the previous artwork & color seed visible until the newly blurred bitmap is ready.
    var artwork by remember(context, key) { mutableStateOf(cacheKey?.let(watchArtworkCache::get)) }
    LaunchedEffect(context, cacheKey) {
        if (key == null || cacheKey == null) {
            artwork = null
            return@LaunchedEffect
        }
        watchArtworkCache.get(cacheKey)?.let { cached ->
            cached.seed?.let { watchSeedCache.put(key, it) }
            artwork = cached
            return@LaunchedEffect
        }
        artwork = withContext(Dispatchers.IO) {
            val local = isLocalAudioReference(key)
            val original = loadWearCover(context, key, PLAYER_ARTWORK_SIZE) ?: return@withContext null
            try {
                withContext(Dispatchers.Default) {
                    val coroutine = currentCoroutineContext()
                    createPlayerArtwork(original, blurSigma = blurSigma) { coroutine.ensureActive() }
                }
            } finally {
                if (local) original.recycle() // Coil retains ownership of its decoded images.
            }
        }?.also { created ->
            watchArtworkCache.put(cacheKey, created)
            created.seed?.let { watchSeedCache.put(key, it) }
        } ?: artwork
    }
    return artwork
}

@Composable
internal fun rememberWearTrackThumbnail(artworkUri: String?): ImageBitmap? {
    val override = LocalWearArtworkOverride.current(artworkUri)
    if (override != null) return override
    val context = LocalContext.current
    val isLocalMedia = artworkUri != null && isLocalAudioReference(artworkUri)
    var thumbnail by remember(context, artworkUri) {
        mutableStateOf(if (isLocalMedia) watchThumbnailCache.get(artworkUri) else null)
    }
    LaunchedEffect(context, artworkUri, isLocalMedia) {
        if (!isLocalMedia || thumbnail != null) return@LaunchedEffect
        val uri = localAudioUri(artworkUri)
        thumbnail = withContext(Dispatchers.IO) {
            loadLocalCover(context, uri, TRACK_THUMBNAIL_SIZE)?.asImageBitmap()
        }?.also { watchThumbnailCache.put(artworkUri, it) }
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
        val effectiveSeed = artworkSeed ?: systemSeed
        val variant = if (artworkSeed != null) lxAdaptiveColorVariant(effectiveSeed) else LxColorVariant.TonalSpot
        val colors = lxMaterialScheme(effectiveSeed, darkTheme, variant = variant)
        val surface = Color(colors.surface)
        base.copy(
            primary = Color(colors.primary),
            primaryDim = Color(if (darkTheme) colors.primaryFixedDim else colors.primary),
            onPrimary = Color(colors.onPrimary),
            primaryContainer = if (darkTheme) {
                elevateWearDarkContainer(colors.primaryContainer, minTone = 26.0, maxChroma = 42.0, alpha = 0.90f)
            } else {
                Color(colors.primaryContainer)
            },
            onPrimaryContainer = Color(colors.onPrimaryContainer),
            secondary = Color(colors.secondary),
            secondaryDim = Color(if (darkTheme) colors.secondaryFixedDim else colors.secondary),
            onSecondary = Color(colors.onSecondary),
            secondaryContainer = if (darkTheme) {
                elevateWearDarkContainer(colors.secondaryContainer, minTone = 24.0, maxChroma = 26.0, alpha = 0.88f)
            } else {
                Color(colors.secondaryContainer)
            },
            onSecondaryContainer = Color(colors.onSecondaryContainer),
            tertiary = Color(colors.tertiary),
            tertiaryDim = Color(if (darkTheme) colors.tertiaryFixedDim else colors.tertiary),
            onTertiary = Color(colors.onTertiary),
            tertiaryContainer = if (darkTheme) {
                elevateWearDarkContainer(colors.tertiaryContainer, minTone = 24.0, maxChroma = 26.0, alpha = 0.88f)
            } else {
                Color(colors.tertiaryContainer)
            },
            onTertiaryContainer = Color(colors.onTertiaryContainer),
            background = if (darkTheme) surface.limitDarkSurface() else surface,
            onBackground = Color(colors.onSurface),
            surfaceContainer = if (darkTheme) {
                elevateWearDarkContainer(colors.surfaceContainer, minTone = 20.0, maxChroma = 13.0, alpha = 0.90f)
            } else {
                Color(colors.surfaceContainer)
            },
            surfaceContainerLow = if (darkTheme) {
                elevateWearDarkContainer(colors.surfaceContainerLow, minTone = 15.0, maxChroma = 11.0, alpha = 0.86f)
            } else {
                Color(colors.surfaceContainerLow)
            },
            surfaceContainerHigh = if (darkTheme) {
                elevateWearDarkContainer(colors.surfaceContainerHigh, minTone = 25.0, maxChroma = 15.0, alpha = 0.94f)
            } else {
                Color(colors.surfaceContainerHigh)
            },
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

@Composable
internal fun animateWearColorScheme(target: ColorScheme): ColorScheme {
    if (LocalReduceMotion.current) return target
    val spec = remember { tween<Color>(durationMillis = 380, easing = FastOutSlowInEasing) }
    val primary by animateColorAsState(target.primary, spec, label = "csPrimary")
    val primaryDim by animateColorAsState(target.primaryDim, spec, label = "csPrimaryDim")
    val onPrimary by animateColorAsState(target.onPrimary, spec, label = "csOnPrimary")
    val primaryContainer by animateColorAsState(target.primaryContainer, spec, label = "csPrimaryContainer")
    val onPrimaryContainer by animateColorAsState(target.onPrimaryContainer, spec, label = "csOnPrimaryContainer")
    val secondary by animateColorAsState(target.secondary, spec, label = "csSecondary")
    val secondaryDim by animateColorAsState(target.secondaryDim, spec, label = "csSecondaryDim")
    val onSecondary by animateColorAsState(target.onSecondary, spec, label = "csOnSecondary")
    val secondaryContainer by animateColorAsState(target.secondaryContainer, spec, label = "csSecondaryContainer")
    val onSecondaryContainer by animateColorAsState(target.onSecondaryContainer, spec, label = "csOnSecondaryContainer")
    val tertiary by animateColorAsState(target.tertiary, spec, label = "csTertiary")
    val tertiaryDim by animateColorAsState(target.tertiaryDim, spec, label = "csTertiaryDim")
    val onTertiary by animateColorAsState(target.onTertiary, spec, label = "csOnTertiary")
    val tertiaryContainer by animateColorAsState(target.tertiaryContainer, spec, label = "csTertiaryContainer")
    val onTertiaryContainer by animateColorAsState(target.onTertiaryContainer, spec, label = "csOnTertiaryContainer")
    val background by animateColorAsState(target.background, spec, label = "csBackground")
    val onBackground by animateColorAsState(target.onBackground, spec, label = "csOnBackground")
    val surfaceContainer by animateColorAsState(target.surfaceContainer, spec, label = "csSurfaceContainer")
    val surfaceContainerLow by animateColorAsState(target.surfaceContainerLow, spec, label = "csSurfaceContainerLow")
    val surfaceContainerHigh by animateColorAsState(target.surfaceContainerHigh, spec, label = "csSurfaceContainerHigh")
    val onSurface by animateColorAsState(target.onSurface, spec, label = "csOnSurface")
    val onSurfaceVariant by animateColorAsState(target.onSurfaceVariant, spec, label = "csOnSurfaceVariant")
    val outline by animateColorAsState(target.outline, spec, label = "csOutline")
    val outlineVariant by animateColorAsState(target.outlineVariant, spec, label = "csOutlineVariant")
    return target.copy(
        primary = primary,
        primaryDim = primaryDim,
        onPrimary = onPrimary,
        primaryContainer = primaryContainer,
        onPrimaryContainer = onPrimaryContainer,
        secondary = secondary,
        secondaryDim = secondaryDim,
        onSecondary = onSecondary,
        secondaryContainer = secondaryContainer,
        onSecondaryContainer = onSecondaryContainer,
        tertiary = tertiary,
        tertiaryDim = tertiaryDim,
        onTertiary = onTertiary,
        tertiaryContainer = tertiaryContainer,
        onTertiaryContainer = onTertiaryContainer,
        background = background,
        onBackground = onBackground,
        surfaceContainer = surfaceContainer,
        surfaceContainerLow = surfaceContainerLow,
        surfaceContainerHigh = surfaceContainerHigh,
        onSurface = onSurface,
        onSurfaceVariant = onSurfaceVariant,
        outline = outline,
        outlineVariant = outlineVariant,
    )
}
