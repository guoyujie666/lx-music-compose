package cn.guoyujie666.music.compose.wear

import android.net.Uri
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.LocalTextStyle
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import cn.guoyujie666.music.compose.core.model.KnownSources
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.runtime.LaunchedEffect
import coil3.request.crossfade

internal fun Modifier.scrollLongTitle(): Modifier = basicMarquee(
    iterations = Int.MAX_VALUE,
    initialDelayMillis = 1_200,
    repeatDelayMillis = 1_800,
    velocity = 28.dp,
)

private val TrackRowContentPadding = PaddingValues(start = 8.dp, top = 6.dp, end = 14.dp, bottom = 6.dp)
private val TrackCoverShape = RoundedCornerShape(10.dp)

/**
 * Unified Wear Material 3 song list row with album cover artwork and an active playback indicator.
 *
 * Active tracks use a calm OLED-friendly tonal container (`primaryContainer`) with an accented
 * title and an animated 3-bar equalizer (or pause glyph) overlaid over the dimmed cover artwork.
 */
@Composable
internal fun WearTrackRow(
    track: WearTrack,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    isCurrent: Boolean = false,
    isPlaying: Boolean = false,
    transformation: SurfaceTransformation? = null,
    localQuality: WearLocalAudioQuality? = null,
    qualityBadge: WearQualityBadge? = localQuality?.let { WearQualityBadge(it) },
    sourceBadge: String? = null,
) {
    val activeStatusLabel = stringResource(
        if (isPlaying) R.string.track_status_playing else R.string.track_status_paused,
    )
    val colors = if (isCurrent) {
        ButtonDefaults.filledTonalButtonColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.primary,
            secondaryContentColor = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.88f),
            iconColor = MaterialTheme.colorScheme.primary,
        )
    } else {
        ButtonDefaults.filledTonalButtonColors()
    }

    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .fillMaxWidth()
            .semantics { if (isCurrent) stateDescription = activeStatusLabel },
        colors = colors,
        contentPadding = TrackRowContentPadding,
        transformation = transformation,
        icon = {
            WearTrackCover(
                artworkUri = track.artworkUri ?: track.mediaId?.takeIf(::isLocalAudioReference),
                size = 36.dp,
                isCurrent = isCurrent,
                isPlaying = isPlaying,
            )
        },
        label = {
            WearSongTitle(
                title = track.title,
                qualityBadge = qualityBadge,
                fontWeight = if (isCurrent) FontWeight.SemiBold else null,
            )
        },
        secondaryLabel = when {
            isCurrent -> ({
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    WearStatusDot(isPlaying = isPlaying)
                    sourceBadge?.let { WearSourceBadge(it) }
                    Text(
                        text = track.artist.ifBlank { activeStatusLabel },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            })
            sourceBadge != null -> ({ WearSourceSubtitle(sourceBadge, track.artist) })
            track.artist.isNotBlank() -> ({
                Text(track.artist, maxLines = 1, overflow = TextOverflow.Ellipsis)
            })
            else -> null
        },
    )
}

/** Match the phone's compact provider abbreviations, not the display-name preference. */
internal fun aggregateSearchSourceBadge(searchSource: String, resultSource: String): String? =
    if (searchSource != KnownSources.ALL) null else when (resultSource) {
        KnownSources.KW -> "KW"
        KnownSources.KG -> "KG"
        KnownSources.TX -> "QQ"
        KnownSources.WY -> "WY"
        KnownSources.MG -> "MG"
        KnownSources.SD -> "SD"
        else -> null
    }

@Composable
private fun WearSourceBadge(label: String) {
    val colors = MaterialTheme.colorScheme
    Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        color = colors.onSecondaryContainer,
        modifier = Modifier.testTag("wear-search-source-badge")
            .background(colors.secondaryContainer, RoundedCornerShape(4.dp))
            .padding(horizontal = 4.dp),
    )
}

/** Use the subtitle line so source and quality badges never compete for title marquee width. */
@Composable
internal fun WearSourceSubtitle(sourceBadge: String, subtitle: String) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WearSourceBadge(sourceBadge)
        if (subtitle.isNotBlank()) {
            Text(subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Reserve the short colored badge outside the title's marquee viewport. */
@Composable
internal fun WearSongTitle(
    title: String,
    qualityBadge: WearQualityBadge?,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    fontWeight: FontWeight? = null,
    textAlign: TextAlign? = null,
) {
    if (qualityBadge == null) {
        Text(
            text = title,
            modifier = modifier.scrollLongTitle(),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = style,
            fontWeight = fontWeight,
            textAlign = textAlign,
        )
        return
    }
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            modifier = Modifier.weight(1f, fill = false).scrollLongTitle(),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = style,
            fontWeight = fontWeight,
            textAlign = textAlign,
        )
        val colors = MaterialTheme.colorScheme
        val (background, content) = when (qualityBadge.tone) {
            WearLocalAudioQuality.HiRes -> colors.primary to colors.onPrimary
            WearLocalAudioQuality.SQ -> colors.secondary to colors.onSecondary
            WearLocalAudioQuality.HQ -> colors.tertiary to colors.onTertiary
            WearLocalAudioQuality.Standard -> colors.surfaceContainerHigh to colors.onSurface
        }
        Text(
            text = stringResource(qualityBadge.labelRes),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            color = content,
            modifier = Modifier.testTag("wear-local-quality-badge")
                .background(background, RoundedCornerShape(4.dp))
                .padding(horizontal = 4.dp),
        )
    }
}

@Composable
internal fun WearTrackCover(
    artworkUri: String?,
    size: Dp = 36.dp,
    isCurrent: Boolean = false,
    isPlaying: Boolean = false,
    modifier: Modifier = Modifier,
    imageSizePx: Int = 96,
    onArtworkReady: ((androidx.compose.ui.graphics.ImageBitmap) -> Unit)? = null,
) {
    val localThumb = rememberWearTrackThumbnail(artworkUri, imageSizePx)
    LaunchedEffect(localThumb) { if (localThumb != null) onArtworkReady?.invoke(localThumb) }
    val isRemoteOrImageUri = remember(artworkUri) {
        if (artworkUri.isNullOrBlank()) return@remember false
        val scheme = Uri.parse(artworkUri).scheme?.lowercase()
        onlineCoverUrl(artworkUri) != null || scheme == "android.resource" ||
            (scheme == "file" && !isLocalAudioReference(artworkUri))
    }
    val fallbackBg = if (isCurrent) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val fallbackTint = if (isCurrent) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    Box(
        modifier = modifier
            .size(size)
            .clip(TrackCoverShape)
            .background(fallbackBg),
        contentAlignment = Alignment.Center,
    ) {
        // Always keep a subtle fallback icon underneath while remote artwork loads or fails.
        if (!isCurrent || (localThumb == null && !isRemoteOrImageUri)) {
            Icon(
                imageVector = Icons.Rounded.MusicNote,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = fallbackTint,
            )
        }

        if (localThumb != null) {
            Image(
                bitmap = localThumb,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else if (isRemoteOrImageUri && artworkUri != null) {
            val context = LocalContext.current
            AsyncImage(
                model = remember(context, artworkUri, imageSizePx) {
                    ImageRequest.Builder(context)
                        .data(onlineCoverUrl(artworkUri) ?: artworkUri)
                        .size(imageSizePx)
                        .crossfade(imageSizePx <= 96)
                        .apply { if (onArtworkReady != null) allowHardware(false) }
                        .build()
                },
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                onSuccess = { state -> onArtworkReady?.invoke(state.result.image.toBitmap().asImageBitmap()) },
            )
        }

        if (isCurrent) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.50f)),
                contentAlignment = Alignment.Center,
            ) {
                if (isPlaying) {
                    WearEqualizerBars(color = MaterialTheme.colorScheme.primary)
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Pause,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

@Composable
private fun WearEqualizerBars(color: Color) {
    val transition = rememberInfiniteTransition(label = "wear_eq")
    val bar1 by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 520, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "eq_bar1",
    )
    val bar2 by transition.animateFloat(
        initialValue = 0.92f,
        targetValue = 0.30f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 420, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "eq_bar2",
    )
    val bar3 by transition.animateFloat(
        initialValue = 0.45f,
        targetValue = 0.85f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 600, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "eq_bar3",
    )
    Row(
        modifier = Modifier.height(14.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        listOf(bar1, bar2, bar3).forEach { fraction ->
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .fillMaxHeight(fraction.coerceIn(0.25f, 1f))
                    .clip(RoundedCornerShape(1.5.dp))
                    .background(color),
            )
        }
    }
}

@Composable
private fun WearStatusDot(isPlaying: Boolean) {
    val accent = MaterialTheme.colorScheme.primary
    Box(
        modifier = Modifier
            .size(6.dp)
            .clip(CircleShape)
            .then(
                if (isPlaying) {
                    Modifier.background(accent)
                } else {
                    Modifier.border(1.2.dp, accent.copy(alpha = 0.85f), CircleShape)
                },
            ),
    )
}
