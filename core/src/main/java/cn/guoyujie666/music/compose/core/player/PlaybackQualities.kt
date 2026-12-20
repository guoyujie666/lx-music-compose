package cn.guoyujie666.music.compose.core.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.ContentMetadata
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
fun probePlaybackQualities(current: Quality?, resolve: suspend (Quality) -> ProbedStream?) = flow {
    val seen = mutableSetOf<String>()
    for (quality in playbackQualityOptions.sortedBy { it != current }) {
        val stream = try {
            withTimeoutOrNull(12_000L) { resolve(quality) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        currentCoroutineContext().ensureActive()
        if (stream != null && seen.add(stream.url)) emit(quality to stream)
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

private const val PROBE_BYTES = 8192

internal fun streamLength(status: Int, range: String?, length: String?): Long? = when (status) {
    206 -> range?.substringAfter('/', "")?.trim()?.toLongOrNull()
    200 -> length?.toLongOrNull()
    else -> null
}?.takeIf { it > 0 }

private data class Sample(val data: ByteArray, val total: Long?)

@OptIn(UnstableApi::class)
private suspend fun DataSource.readSample(): ByteArray {
    val buffer = ByteArray(PROBE_BYTES)
    var count = 0
    while (count < buffer.size) {
        currentCoroutineContext().ensureActive()
        val n = read(buffer, count, buffer.size - count)
        if (n <= 0) break
        count += n
    }
    return if (count == buffer.size) buffer else buffer.copyOf(count)
}

@OptIn(UnstableApi::class)
private suspend fun sampleHttp(uri: Uri, offset: Int): Sample? {
    val source = streamHttpFactory(timeoutMs = 3_000)
        .setContentTypePredicate { type ->
            val mime = type.orEmpty().lowercase()
            !mime.startsWith("text/") && "json" !in mime && "xml" !in mime && !mime.startsWith("image/")
        }
        .createDataSource()
    try {
        // Keep DataSpec.position at zero: if Range is ignored, Media3 must not skip
        // a large embedded cover by downloading it.
        source.setRequestProperty("Range", "bytes=$offset-${offset + PROBE_BYTES - 1}")
        source.open(DataSpec.Builder().setUri(uri).build())
        fun header(name: String) = source.responseHeaders.entries.firstOrNull { it.key.equals(name, true) }?.value?.firstOrNull()
        val status = source.responseCode
        val range = header("Content-Range")
        if (offset != 0 && (status != 206 || range?.startsWith("bytes $offset-", true) != true)) return null
        val total = streamLength(status, range, header("Content-Length"))
        return Sample(source.readSample(), total)
    } catch (_: IOException) {
        return null
    } finally {
        runCatching { source.close() }
    }
}

private suspend fun inspectSamples(read: suspend (Int) -> Sample?): AudioStreamInfo? {
    val first = read(0)?.takeIf { it.data.isNotEmpty() } ?: return null
    val offset = id3End(first.data)
    if (offset > first.data.size - 64 && offset > 0 && offset < (first.total ?: Long.MAX_VALUE)) {
        val second = read(offset)
        if (second != null && second.data.isNotEmpty()) return audioStreamInfo(second.data, first.total ?: second.total)
    }
    return audioStreamInfo(first.data, first.total, offset)
}

suspend fun probeAudioStream(uri: Uri): AudioStreamInfo? = withContext(Dispatchers.IO) {
    inspectSamples { sampleHttp(uri, it) }
}

@OptIn(UnstableApi::class)
internal suspend fun probeCachedAudio(cache: Cache, url: String): AudioStreamInfo {
    val size = ContentMetadata.getContentLength(cache.getContentMetadata(url)).takeIf { it > 0 }
    val factory = CacheDataSource.Factory().setCache(cache).setCacheWriteDataSinkFactory(null)
    return inspectSamples { offset ->
        val source = factory.createDataSource()
        try {
            source.open(DataSpec.Builder().setUri(url).setPosition(offset.toLong()).setLength(PROBE_BYTES.toLong()).build())
            Sample(source.readSample(), size)
        } catch (_: IOException) {
            null
        } finally {
            runCatching { source.close() }
        }
    } ?: AudioStreamInfo(bytes = size)
}
