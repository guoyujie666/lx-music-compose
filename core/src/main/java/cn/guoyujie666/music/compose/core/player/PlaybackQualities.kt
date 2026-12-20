package cn.guoyujie666.music.compose.core.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import cn.guoyujie666.music.compose.core.model.KnownQualities
import cn.guoyujie666.music.compose.core.model.Quality
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

val playbackQualityOptions = listOf(
    KnownQualities._128K, KnownQualities._192K, KnownQualities._320K,
    KnownQualities.FLAC, KnownQualities.FLAC_24BIT,
)

// Probe one tier at a time. Never let a late response outlive its song or menu.
fun probePlaybackQualities(current: Quality?, resolve: suspend (Quality) -> String?) = flow {
    val seen = mutableSetOf<String>()
    for (quality in playbackQualityOptions) {
        if (quality == current) continue
        val url = try {
            withTimeoutOrNull(12_000L) { resolve(quality) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        currentCoroutineContext().ensureActive()
        if (!url.isNullOrBlank() && seen.add(url)) emit(quality to url)
    }
}

@OptIn(UnstableApi::class)
fun streamHttpFactory(timeoutMs: Int) = DefaultHttpDataSource.Factory()
    .setUserAgent("Mozilla/5.0 (Windows NT 10.0; WOW64) AppleWebKit/537.36")
    .setDefaultRequestProperties(mapOf(
        "Accept" to "audio/*, application/octet-stream, */*",
        "Accept-Encoding" to "identity",
    ))
    .setConnectTimeoutMs(timeoutMs)
    .setReadTimeoutMs(timeoutMs)
    .setAllowCrossProtocolRedirects(true)

// Request a small range using the same HTTP settings as playback. Some CDNs reject HEAD.
@OptIn(UnstableApi::class)
suspend fun canOpenAudioStream(uri: Uri): Boolean = withContext(Dispatchers.IO) {
    val source = streamHttpFactory(timeoutMs = 3_000)
        .setContentTypePredicate { type ->
            val mime = type.orEmpty().lowercase()
            !mime.startsWith("text/") && "json" !in mime && "xml" !in mime && !mime.startsWith("image/")
        }
        .createDataSource()
    try {
        val sample = ByteArray(32)
        source.open(DataSpec.Builder().setUri(uri).setLength(sample.size.toLong()).build())
        source.read(sample, 0, sample.size) > 0
    } catch (_: IOException) {
        false
    } finally {
        runCatching { source.close() }
    }
}
