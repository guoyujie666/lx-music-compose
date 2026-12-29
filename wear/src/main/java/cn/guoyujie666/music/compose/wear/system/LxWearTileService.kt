package cn.guoyujie666.music.compose.wear.system

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.media.MediaMetadataRetriever
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.provider.MediaStore
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.DeviceParametersBuilders
import androidx.wear.protolayout.DimensionBuilders.dp
import androidx.wear.protolayout.DimensionBuilders.expand
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.protolayout.material3.ButtonStyle
import androidx.wear.protolayout.material3.MaterialScope
import androidx.wear.protolayout.material3.Typography
import androidx.wear.protolayout.material3.backgroundImage
import androidx.wear.protolayout.material3.button
import androidx.wear.protolayout.material3.materialScope
import androidx.wear.protolayout.material3.primaryLayout
import androidx.wear.protolayout.material3.text
import androidx.wear.protolayout.material3.textEdgeButton
import androidx.wear.protolayout.types.argb
import androidx.wear.protolayout.types.layoutString
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import cn.guoyujie666.music.compose.wear.R
import cn.guoyujie666.music.compose.wear.WearActivity
import cn.guoyujie666.music.compose.wear.WearPlaybackStateStore
import cn.guoyujie666.music.compose.wear.isOnlineTrack
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import java.nio.ByteBuffer

internal data class LxWearTileTrack(
    val mediaId: String,
    val title: String,
    val artist: String,
    val artworkUri: String? = null,
    val audioUri: String? = null,
)

internal data class LxWearTileSnapshot(
    val tracks: List<LxWearTileTrack> = emptyList(),
    val hasQueue: Boolean = tracks.isNotEmpty(),
) {
    val resourcesVersion: String
        get() {
            val sig = tracks.joinToString("|") { "${it.mediaId}:${it.artworkUri.orEmpty()}" }
            return "v5_${sig.hashCode().toUInt().toString(16)}"
        }
}

/**
 * Wear OS Material 3 Expressive Recommendation Tile built with ProtoLayout Material 3:
 * - `materialScope` + `primaryLayout` with dynamic theme support
 * - `titleSlot`: clickable "为您推荐" header triggering LoadAction("refresh")
 * - `mainSlot`: two stacked Material 3 `button` cards (`expand()` width & height) with
 *   native `backgroundImage` cover artwork & automatic Wear Material 3 scrim/clipping
 * - `bottomSlot`: curved Material 3 `textEdgeButton` ("我的曲库") hugging the circular bezel
 */
class LxWearTileService : TileService() {

    private var refreshOffset = 0

    override fun onTileRequest(requestParams: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> {
        if (requestParams.currentState.lastClickableId == CLICK_REFRESH) {
            refreshOffset++
        }
        val snapshot = readSnapshot(applicationContext, offset = refreshOffset)
        val layoutElement = buildLxWearTileLayout(
            context = applicationContext,
            deviceParameters = requestParams.deviceConfiguration,
            snapshot = snapshot,
        )
        val timeline = TimelineBuilders.Timeline.Builder()
            .addTimelineEntry(
                TimelineBuilders.TimelineEntry.Builder()
                    .setLayout(
                        LayoutElementBuilders.Layout.Builder()
                            .setRoot(layoutElement)
                            .build(),
                    )
                    .build(),
            )
            .build()
        val tile = TileBuilders.Tile.Builder()
            .setResourcesVersion(snapshot.resourcesVersion)
            .setTileTimeline(timeline)
            .build()
        return Futures.immediateFuture(tile)
    }

    override fun onTileResourcesRequest(
        requestParams: RequestBuilders.ResourcesRequest,
    ): ListenableFuture<ResourceBuilders.Resources> {
        val snapshot = readSnapshot(applicationContext, offset = refreshOffset)
        val builder = ResourceBuilders.Resources.Builder()
            .setVersion(requestParams.version.ifBlank { snapshot.resourcesVersion })

        snapshot.tracks.take(2).forEachIndexed { index, track ->
            val bitmap = loadTrackArtworkBitmap(applicationContext, track, targetW = COVER_WIDTH_PX, targetH = COVER_HEIGHT_PX)
            if (bitmap != null) {
                val rgb565 = toRgb565Bytes(bitmap)
                val w = bitmap.width
                val h = bitmap.height
                bitmap.recycle()
                builder.addIdToImageMapping(
                    coverResId(index),
                    ResourceBuilders.ImageResource.Builder()
                        .setInlineResource(
                            ResourceBuilders.InlineImageResource.Builder()
                                .setData(rgb565)
                                .setWidthPx(w)
                                .setHeightPx(h)
                                .setFormat(ResourceBuilders.IMAGE_FORMAT_RGB_565)
                                .build(),
                        )
                        .build(),
                )
            }
        }
        return Futures.immediateFuture(builder.build())
    }

    companion object {
        private const val COVER_WIDTH_PX = 240
        private const val COVER_HEIGHT_PX = 84
        internal const val CLICK_REFRESH = "refresh"
        internal const val EXTRA_TILE_TARGET = "wear_tile_target"
        internal const val TARGET_NOW_PLAYING = "now_playing"
        internal const val TARGET_FAVORITES = "love"
        internal const val TARGET_LOCAL = "local"
        internal const val TARGET_PLAYLISTS = "playlists"
        internal const val TARGET_DOWNLOADS = "downloads"
        internal const val TARGET_DISCOVER = "discover"
        internal const val TARGET_PLAY_TRACK_PREFIX = "play_track:"

        internal fun coverResId(index: Int): String = "cover_$index"

        internal fun readSnapshot(context: Context, offset: Int = 0): LxWearTileSnapshot {
            val pool = ArrayList<LxWearTileTrack>(8)
            val seenIds = HashSet<String>(12)
            val onlineAvailable = isTileNetworkAvailable(context)

            val persisted = runCatching { WearPlaybackStateStore(context).load() }.getOrNull()
            val queue = persisted?.queue.orEmpty()
            if (queue.isNotEmpty()) {
                val startIdx = persisted!!.currentIndex.coerceIn(0, queue.lastIndex)
                for (step in queue.indices) {
                    if (pool.size >= 8) break
                    val item = queue[(startIdx + step) % queue.size]
                    if (item.title.isBlank()) continue
                    if (!onlineAvailable && item.isOnlineTrack()) continue
                    if (seenIds.add(item.mediaId)) {
                        pool.add(
                            LxWearTileTrack(
                                mediaId = item.mediaId,
                                title = item.title,
                                artist = item.artist,
                                artworkUri = item.artworkUri ?: item.onlineSong?.meta?.picUrl,
                                audioUri = item.uri,
                            ),
                        )
                    }
                }
            }

            if (pool.size < 4) {
                for (local in queryRecentLocalTracks(context, limit = 6)) {
                    if (pool.size >= 8) break
                    if (seenIds.add(local.mediaId)) {
                        pool.add(local)
                    }
                }
            }

            val picked = if (pool.size <= 2) {
                pool
            } else {
                val shift = (offset * 2).mod(pool.size)
                listOf(pool[shift], pool[(shift + 1) % pool.size])
            }

            return LxWearTileSnapshot(
                tracks = picked,
                hasQueue = queue.isNotEmpty(),
            )
        }

        private fun queryRecentLocalTracks(context: Context, limit: Int): List<LxWearTileTrack> {
            return runCatching {
                val projection = arrayOf(
                    MediaStore.Audio.Media._ID,
                    MediaStore.Audio.Media.TITLE,
                    MediaStore.Audio.Media.ARTIST,
                    MediaStore.Audio.Media.ALBUM_ID,
                )
                val tracks = ArrayList<LxWearTileTrack>(limit)
                context.contentResolver.query(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    projection,
                    "${MediaStore.Audio.Media.IS_MUSIC} != 0",
                    null,
                    "${MediaStore.Audio.Media.DATE_ADDED} DESC",
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndex(MediaStore.Audio.Media._ID)
                    val titleCol = cursor.getColumnIndex(MediaStore.Audio.Media.TITLE)
                    val artistCol = cursor.getColumnIndex(MediaStore.Audio.Media.ARTIST)
                    val albumCol = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM_ID)
                    while (cursor.moveToNext() && tracks.size < limit) {
                        if (idCol < 0 || titleCol < 0) break
                        val id = cursor.getLong(idCol)
                        val title = cursor.getString(titleCol)?.trim().orEmpty()
                        if (title.isBlank()) continue
                        val artist = if (artistCol >= 0) cursor.getString(artistCol)?.trim().orEmpty() else ""
                        val albumId = if (albumCol >= 0) cursor.getLong(albumCol) else -1L
                        val contentUri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
                        val albumArtUri = if (albumId > 0L) {
                            ContentUris.withAppendedId(Uri.parse("content://media/external/audio/albumart"), albumId).toString()
                        } else null
                        tracks.add(
                            LxWearTileTrack(
                                mediaId = contentUri.toString(),
                                title = title,
                                artist = artist,
                                artworkUri = albumArtUri,
                                audioUri = contentUri.toString(),
                            ),
                        )
                    }
                }
                tracks
            }.getOrDefault(emptyList())
        }

        private fun isTileNetworkAvailable(context: Context): Boolean {
            return runCatching {
                val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
                val network = cm.activeNetwork ?: return false
                val caps = cm.getNetworkCapabilities(network) ?: return false
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            }.getOrDefault(false)
        }

        private fun loadTrackArtworkBitmap(
            context: Context,
            track: LxWearTileTrack,
            targetW: Int,
            targetH: Int,
        ): Bitmap? {
            val rawBitmap = decodeFromArtworkUri(context, track.artworkUri, targetW)
                ?: decodeFromAudioEmbeddedArt(context, track.audioUri ?: track.mediaId, targetW)
                ?: return null
            return try {
                // Center-crop to exact wide pill aspect ratio (no horizontal squishing)
                // with a gentle upper bias (35%) so portraits/faces stay well-framed.
                val srcW = rawBitmap.width.coerceAtLeast(1)
                val srcH = rawBitmap.height.coerceAtLeast(1)
                val targetAspect = targetW.toFloat() / targetH.toFloat()
                val srcAspect = srcW.toFloat() / srcH.toFloat()
                val srcRect = if (srcAspect > targetAspect) {
                    val cropW = (srcH * targetAspect).toInt().coerceIn(1, srcW)
                    val left = (srcW - cropW) / 2
                    Rect(left, 0, left + cropW, srcH)
                } else {
                    val cropH = (srcW / targetAspect).toInt().coerceIn(1, srcH)
                    val top = ((srcH - cropH) * 0.35f).toInt().coerceIn(0, srcH - cropH)
                    Rect(0, top, srcW, top + cropH)
                }
                val out = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.RGB_565)
                val canvas = Canvas(out)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                canvas.drawBitmap(rawBitmap, srcRect, Rect(0, 0, targetW, targetH), paint)
                out
            } finally {
                rawBitmap.recycle()
            }
        }

        private fun decodeFromArtworkUri(context: Context, uriStr: String?, targetPx: Int): Bitmap? {
            if (uriStr.isNullOrBlank()) return null
            val uri = runCatching { Uri.parse(uriStr) }.getOrNull() ?: return null
            if (uri.scheme != "content" && uri.scheme != "file") return null
            return runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, targetPx)
                    inPreferredConfig = Bitmap.Config.RGB_565
                }
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            }.getOrNull()
        }

        private fun decodeFromAudioEmbeddedArt(context: Context, audioUriStr: String?, targetPx: Int): Bitmap? {
            if (audioUriStr.isNullOrBlank()) return null
            val uri = runCatching { Uri.parse(audioUriStr) }.getOrNull() ?: return null
            if (uri.scheme != "content" && uri.scheme != "file") return null
            val retriever = MediaMetadataRetriever()
            return try {
                retriever.setDataSource(context, uri)
                val bytes = retriever.embeddedPicture ?: return null
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, targetPx)
                    inPreferredConfig = Bitmap.Config.RGB_565
                }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            } catch (_: Throwable) {
                null
            } finally {
                runCatching { retriever.release() }
            }
        }

        private fun computeInSampleSize(width: Int, height: Int, reqPx: Int): Int {
            var sample = 1
            val minSide = minOf(width, height)
            while (minSide / (sample * 2) >= reqPx) {
                sample *= 2
            }
            return sample.coerceAtLeast(1)
        }

        private fun toRgb565Bytes(bitmap: Bitmap): ByteArray {
            val rgbBitmap = if (bitmap.config == Bitmap.Config.RGB_565) {
                bitmap
            } else {
                bitmap.copy(Bitmap.Config.RGB_565, false) ?: bitmap
            }
            val buf = ByteBuffer.allocate(rgbBitmap.byteCount)
            rgbBitmap.copyPixelsToBuffer(buf)
            if (rgbBitmap !== bitmap) rgbBitmap.recycle()
            return buf.array()
        }

        fun requestUpdate(context: Context) {
            runCatching {
                getUpdater(context).requestUpdate(LxWearTileService::class.java)
            }
        }
    }
}

internal fun buildLxWearTileLayout(
    context: Context,
    deviceParameters: DeviceParametersBuilders.DeviceParameters,
    snapshot: LxWearTileSnapshot,
): LayoutElementBuilders.LayoutElement {
    val headerLabel = context.getString(R.string.tile_recommended)
    val libraryLabel = context.getString(R.string.tile_my_library)
    val unknownArtist = context.getString(R.string.unknown_group)
    val cards = snapshot.tracks.take(2)

    return materialScope(
        context = context,
        deviceConfiguration = deviceParameters,
        allowDynamicTheme = true,
    ) {
        primaryLayout(
            titleSlot = {
                LayoutElementBuilders.Box.Builder()
                    .addContent(
                        text(
                            text = headerLabel.layoutString,
                            typography = Typography.TITLE_SMALL,
                            color = colorScheme.onSurface,
                            maxLines = 1,
                        ),
                    )
                    .setModifiers(
                        ModifiersBuilders.Modifiers.Builder()
                            .setClickable(
                                ModifiersBuilders.Clickable.Builder()
                                    .setId(LxWearTileService.CLICK_REFRESH)
                                    .setOnClick(ActionBuilders.LoadAction.Builder().build())
                                    .build(),
                            )
                            .build(),
                    )
                    .build()
            },
            mainSlot = {
                val column = LayoutElementBuilders.Column.Builder()
                    .setWidth(expand())
                    .setHeight(expand())

                if (cards.isNotEmpty()) {
                    cards.forEachIndexed { index, track ->
                        if (index > 0) {
                            column.addContent(
                                LayoutElementBuilders.Spacer.Builder()
                                    .setHeight(dp(4f))
                                    .build(),
                            )
                        }
                        column.addContent(
                            wearSongTileButton(
                                context = context,
                                track = track,
                                coverResId = LxWearTileService.coverResId(index),
                                unknownArtist = unknownArtist,
                            ),
                        )
                    }
                } else {
                    column.addContent(
                        button(
                            onClick = launchTargetClickable(
                                context = context,
                                id = "tile_open_player",
                                target = LxWearTileService.TARGET_NOW_PLAYING,
                            ),
                            labelContent = {
                                text(
                                    text = context.getString(R.string.app_name).layoutString,
                                    maxLines = 1,
                                )
                            },
                            secondaryLabelContent = {
                                text(
                                    text = context.getString(R.string.tile_open_player).layoutString,
                                    maxLines = 1,
                                )
                            },
                            width = expand(),
                            height = expand(),
                            style = if (deviceConfiguration.screenWidthDp >= 225) {
                                ButtonStyle.defaultButtonStyle()
                            } else {
                                ButtonStyle.smallButtonStyle()
                            },
                        ),
                    )
                }
                column.build()
            },
            bottomSlot = {
                textEdgeButton(
                    onClick = launchTargetClickable(
                        context = context,
                        id = "tile_my_library",
                        target = LxWearTileService.TARGET_LOCAL,
                    ),
                    labelContent = {
                        text(
                            text = libraryLabel.layoutString,
                            maxLines = 1,
                        )
                    },
                )
            },
        )
    }
}

private fun MaterialScope.wearSongTileButton(
    context: Context,
    track: LxWearTileTrack,
    coverResId: String,
    unknownArtist: String,
): LayoutElementBuilders.LayoutElement {
    val hasCover = !track.artworkUri.isNullOrBlank() || !track.audioUri.isNullOrBlank()
    val buttonStyle = if (deviceConfiguration.screenWidthDp >= 225) {
        ButtonStyle.defaultButtonStyle()
    } else {
        ButtonStyle.smallButtonStyle()
    }
    val titleColor = if (hasCover) 0xFFFFFFFF.toInt().argb else colorScheme.onPrimaryContainer
    val artistColor = if (hasCover) 0xDCE8EAED.toInt().argb else colorScheme.onSurfaceVariant
    return button(
        onClick = launchTargetClickable(
            context = context,
            id = "tile_song_${track.mediaId.hashCode()}",
            target = "${LxWearTileService.TARGET_PLAY_TRACK_PREFIX}${track.mediaId}",
        ),
        labelContent = {
            text(
                text = track.title.layoutString,
                color = titleColor,
                maxLines = 1,
            )
        },
        secondaryLabelContent = {
            text(
                text = track.artist.ifBlank { unknownArtist }.layoutString,
                color = artistColor,
                maxLines = 1,
            )
        },
        width = expand(),
        height = expand(),
        style = buttonStyle,
        backgroundContent = if (hasCover) {
            {
                backgroundImage(
                    protoLayoutResourceId = coverResId,
                    contentScaleMode = LayoutElementBuilders.CONTENT_SCALE_MODE_CROP,
                    overlayColor = 0x52000000.toInt().argb,
                )
            }
        } else {
            null
        },
    )
}

private fun launchTargetClickable(
    context: Context,
    id: String,
    target: String,
): ModifiersBuilders.Clickable {
    val activity = ActionBuilders.AndroidActivity.Builder()
        .setPackageName(context.packageName)
        .setClassName(WearActivity::class.java.name)
        .addKeyToExtraMapping(
            LxWearTileService.EXTRA_TILE_TARGET,
            ActionBuilders.stringExtra(target),
        )
        .build()
    val launchAction = ActionBuilders.LaunchAction.Builder()
        .setAndroidActivity(activity)
        .build()
    return ModifiersBuilders.Clickable.Builder()
        .setId(id)
        .setOnClick(launchAction)
        .build()
}
