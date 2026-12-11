package cn.guoyujie666.music.compose.wear.system

import android.content.Context
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.DeviceParametersBuilders
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.protolayout.material3.ButtonDefaults.filledButtonColors
import androidx.wear.protolayout.material3.ButtonDefaults.filledTonalButtonColors
import androidx.wear.protolayout.material3.Typography
import androidx.wear.protolayout.material3.buttonGroup
import androidx.wear.protolayout.material3.materialScope
import androidx.wear.protolayout.material3.primaryLayout
import androidx.wear.protolayout.material3.text
import androidx.wear.protolayout.material3.textButton
import androidx.wear.protolayout.material3.textEdgeButton
import androidx.wear.protolayout.types.layoutString
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import cn.guoyujie666.music.compose.wear.R
import cn.guoyujie666.music.compose.wear.WearActivity
import cn.guoyujie666.music.compose.wear.WearPlaybackStateStore
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

internal data class LxWearTileSnapshot(
    val trackTitle: String?,
    val trackArtist: String?,
    val hasQueue: Boolean,
)

/**
 * Pure ProtoLayout Material 3 Wear OS Tile providing instant watch-face access to:
 * - Resume / open Now Playing (bottom EdgeButton)
 * - Favorites (`love`), Local Music, and Playlists (Material 3 ButtonGroup)
 */
class LxWearTileService : TileService() {

    override fun onTileRequest(requestParams: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> {
        val snapshot = readSnapshot(applicationContext)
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
            .setResourcesVersion(RESOURCES_VERSION)
            .setTileTimeline(timeline)
            .build()
        return Futures.immediateFuture(tile)
    }

    override fun onTileResourcesRequest(
        requestParams: RequestBuilders.ResourcesRequest,
    ): ListenableFuture<ResourceBuilders.Resources> {
        return Futures.immediateFuture(
            ResourceBuilders.Resources.Builder()
                .setVersion(RESOURCES_VERSION)
                .build(),
        )
    }

    companion object {
        internal const val RESOURCES_VERSION = "1"
        internal const val EXTRA_TILE_TARGET = "wear_tile_target"
        internal const val TARGET_NOW_PLAYING = "now_playing"
        internal const val TARGET_FAVORITES = "love"
        internal const val TARGET_LOCAL = "local"
        internal const val TARGET_PLAYLISTS = "playlists"
        internal const val TARGET_DOWNLOADS = "downloads"

        internal fun readSnapshot(context: Context): LxWearTileSnapshot {
            val persisted = runCatching { WearPlaybackStateStore(context).load() }.getOrNull()
            val track = persisted?.queue?.getOrNull(persisted.currentIndex) ?: persisted?.queue?.firstOrNull()
            return LxWearTileSnapshot(
                trackTitle = track?.title?.takeIf(String::isNotBlank),
                trackArtist = track?.artist?.takeIf(String::isNotBlank),
                hasQueue = !persisted?.queue.isNullOrEmpty(),
            )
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
    val headerTitle = snapshot.trackTitle ?: context.getString(R.string.tile_label)
    val edgeLabel = context.getString(
        if (snapshot.hasQueue) R.string.tile_resume else R.string.tile_open_player,
    )
    val favLabel = context.getString(R.string.tile_favorites)
    val localLabel = context.getString(R.string.tile_local)
    val playlistsLabel = context.getString(R.string.tile_playlists)

    return materialScope(
        context = context,
        deviceConfiguration = deviceParameters,
    ) {
        primaryLayout(
            titleSlot = {
                text(
                    text = headerTitle.layoutString,
                    typography = Typography.TITLE_SMALL,
                    maxLines = 1,
                )
            },
            mainSlot = {
                buttonGroup {
                    buttonGroupItem {
                        textButton(
                            onClick = launchTargetClickable(context, "tile_fav", LxWearTileService.TARGET_FAVORITES),
                            colors = filledTonalButtonColors(),
                            labelContent = {
                                text(
                                    text = favLabel.layoutString,
                                    typography = Typography.LABEL_SMALL,
                                    maxLines = 1,
                                )
                            },
                        )
                    }
                    buttonGroupItem {
                        textButton(
                            onClick = launchTargetClickable(context, "tile_local", LxWearTileService.TARGET_LOCAL),
                            colors = filledTonalButtonColors(),
                            labelContent = {
                                text(
                                    text = localLabel.layoutString,
                                    typography = Typography.LABEL_SMALL,
                                    maxLines = 1,
                                )
                            },
                        )
                    }
                    buttonGroupItem {
                        textButton(
                            onClick = launchTargetClickable(context, "tile_playlists", LxWearTileService.TARGET_PLAYLISTS),
                            colors = filledTonalButtonColors(),
                            labelContent = {
                                text(
                                    text = playlistsLabel.layoutString,
                                    typography = Typography.LABEL_SMALL,
                                    maxLines = 1,
                                )
                            },
                        )
                    }
                }
            },
            bottomSlot = {
                textEdgeButton(
                    onClick = launchTargetClickable(context, "tile_resume", LxWearTileService.TARGET_NOW_PLAYING),
                    colors = filledButtonColors(),
                    labelContent = {
                        text(
                            text = edgeLabel.layoutString,
                            typography = Typography.LABEL_MEDIUM,
                            maxLines = 1,
                        )
                    },
                )
            },
        )
    }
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
