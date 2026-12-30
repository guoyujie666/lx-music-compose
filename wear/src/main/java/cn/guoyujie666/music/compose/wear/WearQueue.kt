package cn.guoyujie666.music.compose.wear

import android.net.Uri
import android.security.NetworkSecurityPolicy
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.ResolvingDataSource
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.canonicalizeSodaAlias
import cn.guoyujie666.music.compose.core.model.isSodaSource
import cn.guoyujie666.music.compose.core.model.hasUsableSodaIdentity
import cn.guoyujie666.music.compose.core.model.Quality
import cn.guoyujie666.music.compose.core.player.ProbedStream
import cn.guoyujie666.music.compose.core.player.playbackFallbackQualities
import cn.guoyujie666.music.compose.core.player.probeAudioStream
import cn.guoyujie666.music.compose.wear.library.toPlayableMediaItem
import cn.guoyujie666.music.compose.wear.settings.WearSettingsController
import cn.guoyujie666.music.compose.wear.sync.WearSyncController
import cn.guoyujie666.music.compose.wear.userapi.WearResolveUrlResult
import cn.guoyujie666.music.compose.wear.userapi.WearUserApiController
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json

internal data class WearQueue(val items: List<MediaItem>, val index: Int)

// Automatic source fallback replaces only the stream, just like lazy resolution
// of the remaining queue. Keep the selected row's identity across reconnections.
internal fun WearResolveUrlResult.Resolved.queueItemFor(requested: MusicInfo): MediaItem {
    val url = mediaItem.localConfiguration?.uri
    val item = if (switchedSource && url != null) buildOnlineMediaItem(requested, url.toString()) else mediaItem
    return item.withOnlineSong(requested).withStreamQuality(quality)
}

internal fun buildWearQueue(songs: List<MusicInfo>, index: Int, selected: MediaItem? = null): WearQueue? {
    val items = ArrayList<MediaItem>(songs.size)
    var start = -1
    songs.forEachIndexed { i, song ->
        val item = if (i == index && selected != null) selected else song.toQueueItem()
        if (item != null) {
            if (i == index) start = items.size
            items.add(item)
        }
    }
    return if (start < 0) null else WearQueue(items, start)
}

private const val QUEUE_SCHEME = "lxqueue"

internal fun MusicInfo.toQueueItem(): MediaItem? {
    if (isLocal) return toPlayableMediaItem()
    val uri = Uri.fromParts(QUEUE_SCHEME, Json.encodeToString(MusicInfo.serializer(), this), null)
    return buildOnlineMediaItem(this, uri.toString()).withOnlineSong(this)
}

internal fun MediaItem.forWatchNetwork(): MediaItem {
    val uri = localConfiguration?.uri ?: return this
    if (uri.scheme != "http") return this
    val host = uri.host ?: return this
    if (NetworkSecurityPolicy.getInstance().isCleartextTrafficPermitted(host)) return this
    return buildUpon().setUri(uri.buildUpon().scheme("https").build()).build()
}

internal fun buildOnlineMediaItem(song: MusicInfo, resolvedUrl: String): MediaItem {
    val artwork = onlineCoverUrl(song.meta.picUrl)?.let(Uri::parse)
    return MediaItem.Builder()
        .setMediaId(song.id)
        .setUri(Uri.parse(resolvedUrl))
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(song.name)
                .setArtist(song.singer)
                .setAlbumTitle(song.meta.albumName)
                .apply { if (artwork != null) setArtworkUri(artwork) }
                .build(),
        )
        .build()
}

@Singleton
internal class WearStreamResolver @Inject constructor(
    private val userApiController: WearUserApiController,
    private val syncController: WearSyncController,
    private val settingsController: WearSettingsController,
    private val preferences: WearSongQualities,
) {
    suspend fun resolveSong(song: MusicInfo): WearResolveUrlResult {
        val quality = settingsController.uiState.value.playQuality
        if (song.isLocal) return userApiController.resolvePlayableItem(song, quality)
        val canonical = song.canonicalizeSodaAlias()
        val preferred = preferences.get(canonical.id) ?: quality
        return resolve(canonical, preferred, exact = false)
    }

    /** Preparation failed after obtaining a URL. Continue strictly below that tier, never
     * reuse the failed URL or consult a higher global/per-song preference mid-track. */
    suspend fun resolveLowerQuality(song: MusicInfo, failedQuality: Quality, failedUri: Uri): WearResolveUrlResult.Resolved? {
        for (tier in playbackFallbackQualities(failedQuality).drop(1)) {
            val result = resolve(song, tier, exact = true) as? WearResolveUrlResult.Resolved ?: continue
            val uri = result.mediaItem.forWatchNetwork().localConfiguration?.uri ?: continue
            if (uri != failedUri) return result
        }
        return null
    }

    suspend fun probeQuality(song: MusicInfo, quality: Quality): ProbedStream? {
        if (song.isLocal) return null
        val uri = preferences.streamUri(song.id, quality) ?: run {
            val result = resolve(song, quality, exact = true) as? WearResolveUrlResult.Resolved ?: return null
            val candidate = result.mediaItem.forWatchNetwork().localConfiguration?.uri ?: return null
            if (preferences.sameStream(song.id, candidate)) return null
            candidate
        }
        return probeAudioStream(uri)?.let { ProbedStream(uri.toString(), it) }
    }

    private suspend fun resolve(song: MusicInfo, quality: Quality, exact: Boolean): WearResolveUrlResult {
        if (isSodaSource(song.source) && !song.hasUsableSodaIdentity())
            return WearResolveUrlResult.Failed("Unknown Soda track identity")
        // A phone-generated stream URL may only work on the phone's network.
        val local = try {
            withTimeoutOrNull(if (exact) 6_000L else 30_000L) {
                userApiController.resolvePlayableItem(
                    song, quality, exact, fastToggleSource = if (exact) null else settingsController.uiState.value.fastToggleSource,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (local is WearResolveUrlResult.Resolved) return local
        if (local is WearResolveUrlResult.Failed && local.rateLimited) return local
        val proxy = withTimeoutOrNull(8_000L) { syncController.tryProxyResolveUrl(song, quality, exact) }
        val url = proxy?.url
        // Older phones can silently fall back and cannot confirm an exact request.
        val permittedQuality = if (exact) proxy?.resolvedQuality == quality
            else proxy?.resolvedQuality?.let { it in playbackFallbackQualities(quality) } ?: true
        if (proxy?.ok == true && permittedQuality &&
            !url.isNullOrBlank() && Uri.parse(url).scheme in setOf("http", "https")
        ) {
            val actual = (proxy.resolvedSong ?: song).canonicalizeSodaAlias()
            // Older phone versions may return a raw alias without provenance.
            if (isSodaSource(song.source) && (actual.id != song.canonicalizeSodaAlias().id ||
                    !actual.hasUsableSodaIdentity()))
                return WearResolveUrlResult.Failed("Soda proxy identity mismatch")
            return WearResolveUrlResult.Resolved(
                buildOnlineMediaItem(actual, url), actual, actual.source != song.source, proxy.resolvedQuality,
            )
        }
        return local ?: WearResolveUrlResult.Failed("No playable stream")
    }
}

// Media3 opens progressive sources on its loader thread. Retain the URL for range
// requests on this source only, so long queues never need eager stream lookup.
@androidx.annotation.OptIn(UnstableApi::class)
internal class WearQueueResolver(
    private val resolveSong: suspend (MusicInfo) -> WearResolveUrlResult,
) : ResolvingDataSource.Resolver {
    private var previous: Pair<Uri, Uri>? = null

    override fun resolveDataSpec(dataSpec: DataSpec): DataSpec {
        val uri = dataSpec.uri
        if (uri.scheme != QUEUE_SCHEME) return dataSpec
        previous?.takeIf { it.first == uri }?.let { return dataSpec.withUri(it.second) }
        try {
            val song = Json.decodeFromString(MusicInfo.serializer(), uri.schemeSpecificPart!!)
            val result = runBlocking { withTimeoutOrNull(45_000L) { resolveSong(song) } }
            val url = (result as? WearResolveUrlResult.Resolved)?.mediaItem
                ?.forWatchNetwork()?.localConfiguration?.uri ?: throw IOException("No playable stream")
            previous = uri to url
            return dataSpec.withUri(url)
        } catch (e: Exception) {
            throw IOException("Could not resolve queued track", e)
        }
    }
}
