package cn.guoyujie666.music.compose.core.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.ContentMetadataMutations
import java.io.EOFException

/** Playback clears inconsistent entries. Menu probes must not evict in-progress audio. */
@OptIn(UnstableApi::class)
internal fun validatePlaybackCache(cache: Cache, key: String, clearIncomplete: Boolean = true): Boolean = synchronized(cache) {
    val metadata = cache.getContentMetadata(key)
    val expectedBytes = ContentMetadata.getContentLength(metadata)
    val spans = cache.getCachedSpans(key)
    var end = 0L
    if (expectedBytes > 0 && spans.all { span ->
            val file = span.file
            val valid = span.position == end && span.length in 1..(expectedBytes - end) &&
                file != null && file.isFile && file.length() == span.length
            if (valid) end += span.length
            valid
        } && end == expectedBytes
    ) {
        return@synchronized true
    }

    if (!clearIncomplete) return@synchronized false
    if (spans.isNotEmpty()) cache.removeResource(key)
    // Media3 can retain metadata even when no span was committed (e.g. a failed first read).
    val remaining = cache.getContentMetadata(key)
    if (remaining.contains(ContentMetadata.KEY_CONTENT_LENGTH) || remaining.contains(ContentMetadata.KEY_REDIRECTED_URI)) {
        cache.applyContentMetadataMutations(
            key,
            ContentMetadataMutations()
                .remove(ContentMetadata.KEY_CONTENT_LENGTH)
                .remove(ContentMetadata.KEY_REDIRECTED_URI),
        )
    }
    false
}

/** Non-mutating cache completeness check shared by both playback clients. */
@OptIn(UnstableApi::class)
fun isPlaybackCacheComplete(cache: Cache, key: String): Boolean =
    validatePlaybackCache(cache, key, clearIncomplete = false)

/** Prevents a short upstream read from being recorded as the resource's normal end by Media3. */
@OptIn(UnstableApi::class)
internal class LengthCheckedAudioDataSource(private val upstream: DataSource) : DataSource by upstream {
    private var remaining = C.LENGTH_UNSET.toLong()

    override fun open(dataSpec: DataSpec): Long = upstream.open(dataSpec).also { remaining = it }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val bytesRead = upstream.read(buffer, offset, length)
        if (bytesRead == C.RESULT_END_OF_INPUT && remaining > 0) {
            throw EOFException("Audio stream ended with $remaining bytes remaining")
        }
        if (bytesRead > 0 && remaining >= 0) remaining -= bytesRead
        return bytesRead
    }
}
