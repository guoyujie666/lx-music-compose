package cn.guoyujie666.music.compose.core.model

import java.security.MessageDigest

/** The app has one Soda platform (sd), with two possible custom-script wire names. */
fun isSodaSource(source: String): Boolean = source == KnownSources.SD || source == KnownSources.QS

internal fun isValidSodaId(id: String): Boolean =
    id.isNotBlank() && id.length <= 256 && id.none { it.isISOControl() }

private const val ORIGIN_API = "_lx_soda_api"
private const val ORIGIN_ALIAS = "_lx_soda_alias"
private const val ORIGIN_SONG = "_lx_soda_song"
private const val ORIGIN_MUSIC = "_lx_soda_music"
internal const val NATIVE_SODA_TRACK = "_lx_soda_native"
private val originKeys = setOf(ORIGIN_API, ORIGIN_ALIAS, ORIGIN_SONG, ORIGIN_MUSIC)
private const val ALIAS_TRACK_PREFIX = "sd_qsref1_"

internal data class SodaTrackOrigin(
    val apiId: String,
    val wireSource: String,
    val songId: String,
    /** Exact optional source-provided top-level music ID; never guess a prefix. */
    val musicId: String? = null,
) {
    val isValid: Boolean get() = isSodaSource(wireSource) &&
        isValidSodaId(apiId) && isValidSodaId(songId) &&
        (musicId == null || isValidSodaId(musicId))

    fun asExtra(): Map<String, String> = buildMap {
        put(ORIGIN_API, apiId)
        put(ORIGIN_ALIAS, wireSource)
        put(ORIGIN_SONG, songId)
        musicId?.let { put(ORIGIN_MUSIC, it) }
    }

    fun canonicalId(): String {
        // Keep existing native SD IDs intact. An independently named QS catalog
        // has no proven ID equivalence with SD; isolate its cache/playlist ID by
        // selected script and opaque song ID. Retain the exact wire ID in metadata.
        if (wireSource == KnownSources.SD) return "sd_$songId"
        val hash = MessageDigest.getInstance("SHA-256")
            .digest("$apiId\u0000$wireSource\u0000$songId".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return "$ALIAS_TRACK_PREFIX$hash"
    }
}

internal fun Map<String, String>.withoutSodaOrigin(): Map<String, String> = filterKeys { it !in originKeys && it != NATIVE_SODA_TRACK }

internal fun MusicInfo.isNativeSodaTrack(): Boolean {
    val metadata = meta as? MusicInfoMetaOnline ?: return false
    return source == KnownSources.SD && id == "sd_${metadata.songId}" &&
        !hasSodaOriginMarkers() && metadata.extra[NATIVE_SODA_TRACK] == "1"
}

internal fun MusicInfo.hasSodaOriginMarkers(): Boolean =
    (meta as? MusicInfoMetaOnline)?.extra?.keys?.any { it in originKeys } == true

internal fun MusicInfo.sodaTrackOrigin(): SodaTrackOrigin? {
    if (!isSodaSource(source)) return null
    val metadata = meta as? MusicInfoMetaOnline ?: return null
    val extra = metadata.extra
    val origin = SodaTrackOrigin(
        apiId = extra[ORIGIN_API] ?: return null,
        wireSource = extra[ORIGIN_ALIAS] ?: return null,
        songId = extra[ORIGIN_SONG] ?: return null,
        musicId = extra[ORIGIN_MUSIC],
    )
    return origin.takeIf {
        it.isValid && it.songId == metadata.songId &&
            (source != KnownSources.QS || it.wireSource == KnownSources.QS)
    }
}

/** Reserved identity marker: a QS cache ID cannot stand in for the raw wire song ID. */
fun isScopedSodaTrackId(id: String): Boolean = id.startsWith(ALIAS_TRACK_PREFIX)

/**
 * Normalize explicit, internally scoped alias metadata during ingress/restore.
 * An unproven raw QS value is deliberately not relabelled (nor usable by a
 * Soda request). Existing V34 SD tracks retain their original IDs and source.
 */
fun MusicInfo.canonicalizeSodaAlias(): MusicInfo {
    val origin = sodaTrackOrigin() ?: return this
    val canonicalId = origin.canonicalId()
    return if (source == KnownSources.SD && id == canonicalId) this
    else copy(source = KnownSources.SD, id = canonicalId)
}

/** Normalize list ingress without changing ordinary duplicates or playback queue occurrences. */
fun List<MusicInfo>.canonicalizeSodaList(): List<MusicInfo> {
    val normalized = map { it.canonicalizeSodaAlias() }
    val migratedIds = indices.mapNotNull { i -> normalized[i].id.takeIf { normalized[i] != this[i] } }.toSet()
    if (migratedIds.isEmpty()) return normalized
    val seen = hashSetOf<String>()
    return normalized.filter { it.id !in migratedIds || seen.add(it.id) }
}

/** An unknown or damaged alias identity must not be restored from a cache ID. */
fun MusicInfo.hasUsableSodaIdentity(): Boolean {
    val metadata = meta as? MusicInfoMetaOnline ?: return false
    return isValidSodaId(metadata.songId) &&
        (sodaTrackOrigin() != null ||
            (source == KnownSources.SD && !hasSodaOriginMarkers() && !isScopedSodaTrackId(id) && !id.startsWith("qs_")))
}

/** Preserve script provenance and the built-in catalog marker across phone/watch snapshots. */
fun MusicInfo.sodaSyncOrigin(): Map<String, String> =
    sodaTrackOrigin()?.asExtra() ?: if (isNativeSodaTrack()) mapOf(NATIVE_SODA_TRACK to "1") else emptyMap()
