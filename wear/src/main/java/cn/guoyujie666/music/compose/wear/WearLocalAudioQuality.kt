package cn.guoyujie666.music.compose.wear

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.MusicInfoMetaOnline
import cn.guoyujie666.music.compose.core.player.AudioStreamInfo
import cn.guoyujie666.music.compose.core.player.probeLocalAudioInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Approximate local encoding quality, not a claim about the recording/master. */
internal enum class WearLocalAudioQuality(val labelRes: Int) {
    HiRes(R.string.local_quality_hi_res),
    SQ(R.string.local_quality_sq),
    HQ(R.string.local_quality_hq),
    Standard(R.string.local_quality_standard),
}

/** Shared title badge rendering; online labels may differ from measured file labels. */
internal data class WearQualityBadge(
    val tone: WearLocalAudioQuality,
    val labelRes: Int = tone.labelRes,
)

// Exactly mirror phone MusicListItem.highestQualityType/QualityBadge for search.
// Advertised formats are not actual measured stream quality; no URL probing.
private val onlineSearchQualityOrder = mapOf(
    "flac24bit" to 4, "flac" to 3, "ape" to 3, "wav" to 3, "320k" to 2,
)

internal fun MusicInfo.onlineSearchQualityBadge(): WearQualityBadge? {
    val highest = (meta as? MusicInfoMetaOnline)?.qualitys
        ?.filter { it.type in onlineSearchQualityOrder }
        ?.maxByOrNull { onlineSearchQualityOrder.getValue(it.type) }
        ?.type
    return when (highest) {
        "flac24bit" -> WearQualityBadge(WearLocalAudioQuality.HiRes, R.string.online_quality_24bit)
        "flac", "ape", "wav" -> WearQualityBadge(WearLocalAudioQuality.SQ)
        "320k" -> WearQualityBadge(WearLocalAudioQuality.HQ)
        else -> null
    }
}

internal fun AudioStreamInfo.localQuality(): WearLocalAudioQuality? = when (codec) {
    "FLAC", "ALAC", "PCM", "Float PCM" ->
        if ((bits ?: 0) >= 24 && (sampleRate ?: 0) >= 88_200) WearLocalAudioQuality.HiRes
        else WearLocalAudioQuality.SQ
    "MP1", "MP2", "MP3", "AAC", "MP4A", "Opus", "Vorbis", "AC3", "EAC3" ->
        when {
            (kbps ?: 0) >= 256 -> WearLocalAudioQuality.HQ
            (kbps ?: 0) > 0 -> WearLocalAudioQuality.Standard
            else -> null
        }
    else -> null
}

/** The fingerprint is supplied by the existing MediaStore/download listing; no eager scans. */
internal data class WearLocalAudioSource(
    val uri: String,
    val sizeBytes: Long?,
    val modified: Long?,
    val generation: Long? = null,
) {
    val cacheable: Boolean
        get() = (sizeBytes ?: 0L) > 0L && ((modified ?: 0L) > 0L || (generation ?: 0L) > 0L)
}

/** A small, shared, serial cache avoids stampedes when scrolling. Unknown/failed
 * probes without a stable fingerprint aren't cached across row lifetimes. */
internal class WearLocalQualityCache(private val capacity: Int = 512) {
    private data class Result(val quality: WearLocalAudioQuality?)
    private val values = object : LinkedHashMap<WearLocalAudioSource, Result>(16, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<WearLocalAudioSource, Result>?): Boolean =
            size > capacity
    }
    private val mutex = Mutex()

    suspend fun getOrProbe(source: WearLocalAudioSource, probe: () -> AudioStreamInfo?): WearLocalAudioQuality? =
        mutex.withLock {
            if (source.cacheable) values[source]?.let { return@withLock it.quality }
            val info = probe()
            val quality = info?.localQuality()
            // Permission/missing file failures may recover on the next visit.
            if (source.cacheable && info != null) values[source] = Result(quality)
            quality
        }
}

private val localQualityCache = WearLocalQualityCache()

/** Scoped to the lazy row; a disposed row cannot publish a late result. */
@Composable
internal fun rememberWearLocalQuality(source: WearLocalAudioSource): WearLocalAudioQuality? {
    val context = LocalContext.current.applicationContext
    var quality by remember(context, source) { mutableStateOf<WearLocalAudioQuality?>(null) }
    LaunchedEffect(context, source) {
        quality = withContext(Dispatchers.IO) {
            localQualityCache.getOrProbe(source) {
                probeLocalAudioInfo(context.contentResolver, Uri.parse(source.uri))
            }
        }
    }
    return quality
}
