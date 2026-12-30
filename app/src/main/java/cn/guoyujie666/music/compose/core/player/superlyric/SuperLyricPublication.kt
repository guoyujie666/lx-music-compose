package cn.guoyujie666.music.compose.core.player.superlyric

import android.util.Log
import androidx.annotation.RequiresApi
import cn.guoyujie666.music.compose.core.player.PlaybackLyricDocument
import com.hchen.superlyricapi.Publisher
import com.hchen.superlyricapi.SuperLyric
import com.hchen.superlyricapi.model.Line
import com.hchen.superlyricapi.model.Lyric
import com.hchen.superlyricapi.model.Word
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException

/** The session owns a real Media3 item only after URL resolution, not while retaining the old item. */
internal data class SuperLyricSessionTrack(
    val requestId: Long,
    val mediaId: String,
    val title: String,
    val durationMs: Long,
    val ready: Boolean,
)

internal data class SuperLyricPublication(
    val sessionToken: Long,
    val document: PlaybackLyricDocument,
    val mediaId: String,
    val durationMs: Long,
) {
    fun sameTrack(other: SuperLyricPublication) =
        sessionToken == other.sessionToken && mediaId == other.mediaId &&
            document.requestId == other.document.requestId
}

/**
 * Retain an already-published document across seek/rebuffer, but never attach
 * it to the old retained MediaSession item or to another request with the same song.
 */
internal fun selectSuperLyricPublication(
    sessionToken: Long,
    enabled: Boolean,
    document: PlaybackLyricDocument?,
    track: SuperLyricSessionTrack?,
    previous: SuperLyricPublication?,
): SuperLyricPublication? {
    if (!enabled || document == null || document.lines.isEmpty() || track == null ||
        track.requestId != document.requestId || track.title != document.title ||
        !track.mediaId.startsWith("request:${document.requestId}:")
    ) return null
    val target = SuperLyricPublication(sessionToken, document, track.mediaId, track.durationMs.coerceAtLeast(0))
    return if (track.ready) target else previous?.takeIf { it.sameTrack(target) }
}

/** Convert parsed relative word offsets; the Binder API uses absolute milliseconds. */
@RequiresApi(26)
internal fun SuperLyricPublication.toApiLyric(): Lyric? {
    val duration = durationMs.coerceAtLeast(0)
    val upper = if (duration > 0) duration else Long.MAX_VALUE
    val rows = document.lines
        .filter { it.timeMs >= 0L && it.timeMs <= upper }
        .sortedBy { it.timeMs }
    if (rows.isEmpty() || document.songId.isBlank() || document.title.isBlank()) return null
    // Walk equal timestamps together (duet/background lines can share a timestamp).
    val nextTimes = LongArray(rows.size)
    var next = -1L
    for (i in rows.indices.reversed()) {
        if (i < rows.lastIndex && rows[i].timeMs < rows[i + 1].timeMs) next = rows[i + 1].timeMs
        nextTimes[i] = next
    }
    val lines = rows.mapIndexed { index, line ->
        val start = line.timeMs
        val words = line.words.orEmpty().mapNotNull { w ->
            val wordStart = addTime(start, w.startTime.coerceAtLeast(0))
            if (wordStart > upper || w.text.isEmpty()) return@mapNotNull null
            val wordEnd = addTime(wordStart, w.duration.coerceAtLeast(0)).coerceAtMost(upper)
            Word(w.text, wordStart, wordEnd)
        }.sortedBy { it.start }
        val defaultEnd = when {
            nextTimes[index] >= 0 -> nextTimes[index]
            duration > 0 -> duration
            else -> addTime(start, 5000L)
        }
        val end = maxOf(start, defaultEnd, words.maxOfOrNull { it.end } ?: start).coerceAtMost(upper)
        Line(line.text, start, end, words.takeUnless { it.isEmpty() }, line.translation, line.romaji)
    }
    // Distinguish lyric revisions (e.g. cached plain LRC replaced by word timings),
    // including duplicate plays of the same song. No position/progress in this ID.
    val lyricId = "${document.songId}:${document.requestId}:${document.lines.hashCode()}"
    return Lyric(lyricId, document.title, document.artist, document.album, duration, lines)
}

private fun addTime(a: Long, b: Long): Long =
    if (a > Long.MAX_VALUE - b) Long.MAX_VALUE else a + b

internal enum class SuperLyricResult { ACCEPTED, TRACK_MISMATCH, UNAVAILABLE_OR_REJECTED }

internal interface SuperLyricTransport {
    fun publish(publication: SuperLyricPublication): SuperLyricResult
    fun clear()
}

/**
 * Serialized process-wide publisher. Binder calls run on IO, never in a playback or UI callback.
 * StateFlow conflates intermediate targets: queued old work cannot overwrite a newer playback.
 * In-flight synchronous Binder calls cannot be retracted, so immediately clear/replace after return.
 */
internal class SuperLyricPublicationQueue(
    scope: CoroutineScope,
    private val transport: SuperLyricTransport,
    private val retryDelayMs: Long = 400L,
) {
    private val desired = MutableStateFlow<SuperLyricPublication?>(null)

    init {
        scope.launch {
            var published: SuperLyricPublication? = null
            desired.collect { requested ->
                if (requested == published || desired.value != requested) return@collect
                if (published != null && (requested == null || !published!!.sameTrack(requested))) {
                    safely { transport.clear() }
                    published = null
                }
                if (requested == null || desired.value != requested) return@collect
                var result = publish(requested)
                // The MediaSession update can reach the system service shortly after
                // the local READY callback. Retry only this transient rejection,
                // not missing services, general failures, or quota limits.
                if (result == SuperLyricResult.TRACK_MISMATCH && desired.value == requested) {
                    delay(retryDelayMs)
                    if (desired.value == requested) result = publish(requested)
                }
                if (result == SuperLyricResult.ACCEPTED) published = requested
            }
        }
    }

    fun submit(publication: SuperLyricPublication?) {
        desired.value = publication
    }

    private fun publish(requested: SuperLyricPublication): SuperLyricResult =
        safely { transport.publish(requested) } ?: SuperLyricResult.UNAVAILABLE_OR_REJECTED

    private fun <T> safely(block: () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    } catch (_: LinkageError) {
        // ServiceManager is hidden/blocked on some OEMs. Do not disrupt playback.
        null
    }
}

@RequiresApi(26)
internal object OfficialSuperLyricTransport : SuperLyricTransport {
    override fun publish(publication: SuperLyricPublication): SuperLyricResult {
        val doc = publication.toApiLyric() ?: return SuperLyricResult.UNAVAILABLE_OR_REJECTED
        if (!SuperLyric.isAvailable()) return SuperLyricResult.UNAVAILABLE_OR_REJECTED
        val result = SuperLyric.publisher().publish(doc)
        if (result != Publisher.PublishResult.OK) Log.d("SuperLyric", "Publish result: ${result.name}")
        return when (result) {
            Publisher.PublishResult.OK -> SuperLyricResult.ACCEPTED
            Publisher.PublishResult.REJECTED_TRACK_MISMATCH -> SuperLyricResult.TRACK_MISMATCH
            else -> SuperLyricResult.UNAVAILABLE_OR_REJECTED
        }
    }

    override fun clear() {
        SuperLyric.publisher().clear()
    }
}
