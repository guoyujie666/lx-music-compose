package cn.guoyujie666.music.compose.wear

import androidx.compose.runtime.mutableStateMapOf
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.MusicInfoMetaLocal
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Screen-scoped, bounded metadata cache. Missing covers are resolved independently
 * of playback via the existing getPic path. The original song/queue is untouched.
 */
internal class WearPlaylistArtworkLookup(
    private val lookup: suspend (MusicInfo) -> String?,
    private val maxEntries: Int = 128,
) {
    private val resolved = mutableStateMapOf<MusicInfo, String?>()
    // Null results are also entries; don't retry an unavailable cover each time
    // its card recomposes. New screen sessions can retry accordingly.
    internal fun reference(song: MusicInfo?, original: String?): String? {
        if (song == null) return original
        if (song.isLocal) {
            // The normal renderer reads embedded artwork from the local file.
            return original?.takeIf(String::isNotBlank)
                ?: (song.meta as? MusicInfoMetaLocal)?.filePath?.takeIf(::isLocalAudioReference)
        }
        return onlineCoverUrl(original) ?: resolved[song] ?: original?.takeIf(String::isNotBlank)
    }

    suspend fun resolveNear(songs: List<MusicInfo>, selected: Int) {
        // Serial metadata requests mean at most one lookup is active. A replacement
        // page cancels this effect before resolving the next set of nearby cards.
        if (selected !in songs.indices) return
        val candidates = listOfNotNull(
            songs.getOrNull(selected), songs.getOrNull(selected + 1), songs.getOrNull(selected - 1),
        )
        resolveVisible(candidates)
    }

    // A row list invokes this from one collectLatest at the settled viewport.
    // One metadata request at a time, shared with the same bounded positive and
    // negative cache as the cover-flow gallery.
    suspend fun resolveVisible(candidates: List<MusicInfo>) {
        for (song in candidates.distinct()) {
            currentCoroutineContext().ensureActive()
            if (song.isLocal || onlineCoverUrl(song.meta.picUrl) != null || song in resolved) continue
            val url = try {
                withTimeoutOrNull(9_000L) { onlineCoverUrl(lookup(song)) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            currentCoroutineContext().ensureActive()
            if (resolved.size >= maxEntries.coerceAtLeast(1)) resolved.keys.firstOrNull()?.let { resolved.remove(it) }
            resolved[song] = url
        }
    }
}
