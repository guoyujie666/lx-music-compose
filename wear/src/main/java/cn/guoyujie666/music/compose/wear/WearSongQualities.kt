package cn.guoyujie666.music.compose.wear

import android.content.Context
import android.net.Uri
import android.util.LruCache
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import cn.guoyujie666.music.compose.core.model.Quality
import cn.guoyujie666.music.compose.wear.download.wearDownloadQualityOptions
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
internal class WearSongQualities @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences("wear_song_qualities", Context.MODE_PRIVATE)
    private data class Stream(val uri: Uri, val quality: Quality?)
    // Keep resolved queue entries separate from the user's persistent selections.
    private val streams = LruCache<String, Stream>(12)

    fun recordStream(mediaId: String, uri: Uri?, quality: Quality?) {
        if (uri == null) streams.remove(mediaId)
        else if (uri.scheme == "http" || uri.scheme == "https") streams.put(mediaId, Stream(uri, quality))
    }

    fun resolvedQuality(mediaId: String): Quality? = streams.get(mediaId)?.quality

    fun streamUri(mediaId: String, quality: Quality): Uri? = streams.get(mediaId)?.takeIf { it.quality == quality }?.uri

    fun sameStream(mediaId: String, uri: Uri): Boolean = streams.get(mediaId)?.uri == uri

    fun get(mediaId: String): Quality? = prefs.getString(mediaId, null)?.takeIf { it in wearDownloadQualityOptions }

    fun save(mediaId: String, quality: Quality) {
        if (mediaId.isNotBlank() && quality in wearDownloadQualityOptions) {
            prefs.edit().putString(mediaId, quality).apply()
        }
    }
}

internal fun Player.replaceCurrentStream(item: MediaItem, positionMs: Long) {
    val index = currentMediaItemIndex
    replaceMediaItem(index, item)
    seekTo(index, positionMs.coerceAtLeast(0L))
    if (playbackState == Player.STATE_IDLE) prepare()
}
