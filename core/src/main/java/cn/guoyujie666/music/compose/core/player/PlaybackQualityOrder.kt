package cn.guoyujie666.music.compose.core.player

import cn.guoyujie666.music.compose.core.model.KnownQualities
import cn.guoyujie666.music.compose.core.model.Quality

val playbackQualityOptions = listOf(
    KnownQualities._128K, KnownQualities._192K, KnownQualities._320K,
    KnownQualities.FLAC, KnownQualities.FLAC_24BIT,
)

/** Highest-to-lowest attempts, capped at the requested tier. Empty capability information means unknown. */
fun playbackFallbackQualities(preferred: Quality, supported: Collection<Quality>? = null): List<Quality> {
    val index = playbackQualityOptions.indexOf(preferred)
    val candidates = if (index >= 0) playbackQualityOptions.take(index + 1).asReversed()
        else listOf(KnownQualities._128K)
    return candidates.filter { supported.isNullOrEmpty() || it in supported }
}
