package cn.guoyujie666.music.compose.core.player

import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.Quality
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean

private const val FAST_ORIGIN_TIMEOUT_MS = 8_000L
private const val FAST_PREFETCH_DELAY_MS = 600L
private const val FAST_CANDIDATE_TIMEOUT_MS = 15_000L
private const val FAST_STAGGER_MS = 250L
private const val COOLDOWN_MS = 8_000L
private const val COOLDOWN_LIMIT = 200

/** Stop a hedge when the active provider explicitly reports a common rate-limit error.
 * All platform candidates may share the same custom script/server. */
class FastSourceRateLimitException(cause: Throwable) : Exception(cause.message, cause)

fun Throwable.isSourceRateLimited(): Boolean {
    val message = message.orEmpty().lowercase()
    return message == "服务器繁忙" ||
        "请求过于频繁" in message || "请求频繁" in message ||
        "too many requests" in message || "rate limit" in message ||
        Regex("""(?:http\s*|status\s*[:=]?\s*)429\b""").containsMatchIn(message) ||
        message == "429"
}

data class FastSourceCandidateKey(val apiId: String, val source: String, val songId: String, val quality: Quality)

/** Only compete recordings whose identity is strong enough to race without waiting
 * for a higher-scored version. Do not let a title-only match beat the actual song. */
fun isStrongFallbackMatch(origin: MusicInfo, candidate: MusicInfo): Boolean {
    fun normalized(raw: String) = raw.lowercase().replace(
        Regex("""[\s'.,，&"、()（）`~<>|/\[\]!！·\-]+"""), "",
    )
    val name = normalized(origin.name)
    val artist = normalized(origin.singer)
    val otherArtist = normalized(candidate.singer)
    if (origin.source == candidate.source || name.isBlank() || name != normalized(candidate.name) ||
        artist.isBlank() || artist != otherArtist
    ) return false
    fun seconds(value: String?): Int? {
        val parts = value?.split(':') ?: return null
        if (parts.size !in 2..3) return null
        val parsed = parts.map { it.toIntOrNull() ?: return null }
        return parsed.fold(0) { acc, part -> acc * 60 + part }.takeIf { it > 0 }
    }
    val originalLength = seconds(origin.interval)
    val alternateLength = seconds(candidate.interval)
    return originalLength == null || alternateLength == null ||
        kotlin.math.abs(originalLength - alternateLength) <= 5
}

/** A bounded, same-tier race. The only escaping value is the winner; all
 * children, including the delayed metadata search, belong to the caller's
 * playback job. Custom scripts may complete their own HTTP after cancellation;
 * the keyed native bridge ignores those abandoned responses. */
class FastSourceFallback(
    private val maxParallel: Int,
    private val elapsedRealtime: () -> Long,
) {
    init { require(maxParallel > 0) }
    private val failed = LinkedHashMap<FastSourceCandidateKey, Long>()

    private fun cooling(key: FastSourceCandidateKey): Boolean = synchronized(failed) {
        val expire = failed[key] ?: return@synchronized false
        if (expire > elapsedRealtime()) true else {
            failed.remove(key)
            false
        }
    }

    private fun markFailed(key: FastSourceCandidateKey) = synchronized(failed) {
        val now = elapsedRealtime()
        failed.entries.removeAll { it.value <= now }
        failed.remove(key)
        while (failed.size >= COOLDOWN_LIMIT) {
            failed.remove(failed.keys.first())
        }
        failed[key] = now + COOLDOWN_MS
    }

    suspend fun <T : Any> resolve(
        origin: MusicInfo,
        qualities: List<Quality>,
        apiId: String,
        search: suspend () -> List<MusicInfo>,
        resolveOrigin: suspend (Quality) -> T?,
        resolveAlternate: suspend (MusicInfo, Quality) -> T?,
    ): T? = coroutineScope {
        val metadata = async(start = CoroutineStart.LAZY) {
            try {
                search().also { currentCoroutineContext().ensureActive() }
            } catch (e: CancellationException) {
                currentCoroutineContext().ensureActive()
                emptyList()
            } catch (_: Exception) {
                currentCoroutineContext().ensureActive()
                emptyList()
            }
        }
        val prefetch = launch {
            delay(FAST_PREFETCH_DELAY_MS)
            metadata.start()
        }
        var nextOrigin = 0
        val originalRequest = async {
            while (nextOrigin < qualities.size) {
                val tier = qualities[nextOrigin++]
                resolveOrigin(tier)?.let { return@async it }
            }
            null
        }
        try {
            // Wait up to 8s for the original platform's descending quality
            // ladder before considering a substitute. Do not cancel the only
            // viable origin if metadata finds no reliable alternate recording.
            val primary = withTimeoutOrNull(FAST_ORIGIN_TIMEOUT_MS) { originalRequest.await() }
            if (primary != null) return@coroutineScope primary
            val alternateSongs = metadata.await()
                .filter { isStrongFallbackMatch(origin, it) }
                .distinctBy { it.source }
            if (alternateSongs.isEmpty() || originalRequest.isCompleted) {
                // If the original completed while metadata was pending, prefer
                // its result even when a substitute has become available.
                originalRequest.await()?.let { return@coroutineScope it }
                if (alternateSongs.isEmpty()) return@coroutineScope null
            }
            // A reliable replacement is available; abandon the original
            // (the keyed script bridge rejects any late response).
            originalRequest.cancelAndJoin()
            for (tier in qualities) {
                race(alternateSongs, tier, apiId, resolveAlternate)?.let { return@coroutineScope it }
            }
            // A timed-out high tier must not prevent trying remaining lower
            // primary tiers if no reliable alternate was available.
            while (nextOrigin < qualities.size) {
                resolveOrigin(qualities[nextOrigin++])?.let { return@coroutineScope it }
            }
            null
        } finally {
            prefetch.cancel()
            metadata.cancel()
            originalRequest.cancel()
        }
    }

    private sealed interface Outcome<out T> {
        data class Completed<T>(val value: T?) : Outcome<T>
        data class Limited(val error: FastSourceRateLimitException) : Outcome<Nothing>
    }

    private suspend fun <T : Any> race(
        songs: List<MusicInfo>,
        tier: Quality,
        apiId: String,
        request: suspend (MusicInfo, Quality) -> T?,
    ): T? = coroutineScope {
        val tasks = songs.map { song ->
            song to FastSourceCandidateKey(apiId, song.source, song.id, tier)
        }.filterNot { cooling(it.second) }
        val semaphore = Semaphore(maxParallel)
        val settled = AtomicBoolean(false)
        val completed = Channel<Outcome<T>>(tasks.size.coerceAtLeast(1))
        val jobs = tasks.mapIndexed { index, (song, key) ->
            launch {
                delay(index * FAST_STAGGER_MS)
                semaphore.withPermit {
                    if (settled.get()) return@withPermit
                    val outcome = try {
                        val value = withTimeoutOrNull(FAST_CANDIDATE_TIMEOUT_MS) {
                            request(song, tier)
                        }
                        currentCoroutineContext().ensureActive()
                        if (value == null) markFailed(key)
                        Outcome.Completed(value)
                    } catch (e: FastSourceRateLimitException) {
                        Outcome.Limited(e)
                    } catch (e: CancellationException) {
                        currentCoroutineContext().ensureActive()
                        // A provider aborting its own request is a failed candidate.
                        // Parent cancellation still propagates above.
                        markFailed(key)
                        Outcome.Completed(null)
                    } catch (_: Exception) {
                        currentCoroutineContext().ensureActive()
                        markFailed(key)
                        Outcome.Completed(null)
                    }
                    // Stop delayed or permit-blocked candidates as soon as a
                    // terminal outcome exists, even before the receiver runs.
                    if (outcome is Outcome.Limited || outcome is Outcome.Completed && outcome.value != null) {
                        if (settled.compareAndSet(false, true)) completed.send(outcome)
                    } else if (!settled.get()) completed.send(outcome)
                }
            }
        }
        try {
            repeat(tasks.size) {
                when (val outcome = completed.receive()) {
                    is Outcome.Completed -> outcome.value?.let { return@coroutineScope it }
                    is Outcome.Limited -> throw outcome.error
                }
            }
            null
        } finally {
            jobs.forEach { it.cancel() }
            completed.cancel()
        }
    }
}
