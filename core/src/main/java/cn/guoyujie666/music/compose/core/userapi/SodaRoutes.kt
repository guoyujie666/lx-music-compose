package cn.guoyujie666.music.compose.core.userapi

import cn.guoyujie666.music.compose.core.model.*

/** Script capability names are host-neutral; both wire aliases have the same whitelist. */
internal val sodaMetadataActions = setOf(
    "searchMusic", "tipSearch", "hotSearch", "searchSongList", "getSongListTags", "getSongList",
    "getSongListDetail", "getLeaderboards", "getLeaderboardDetail", "getHotComments", "getNewComments",
)
internal val sodaQualityWhitelist = listOf(KnownQualities._128K, KnownQualities._320K, KnownQualities.FLAC)

internal data class SodaRoute(val apiId: String, val wireSource: String) {
    fun declaration(info: UserApiInfo): UserApiSourceInfo? =
        info.sources?.get(wireSource)?.takeIf { apiId == info.id && it.type == "music" }
}

private fun UserApiInfo.sodaRoutes(): List<SodaRoute> {
    if (!isValidSodaId(id)) return emptyList()
    return listOf(KnownSources.SD, KnownSources.QS).mapNotNull { alias ->
        SodaRoute(id, alias).takeIf { it.declaration(this) != null }
    }
}

/** Pick one whole namespace for discovery, never union separate declarations. */
internal fun UserApiInfo.preferredSodaRoute(): SodaRoute? {
    val routes = sodaRoutes()
    return routes.firstOrNull { "searchMusic" in it.declaration(this)?.actions.orEmpty() }
        ?: routes.firstOrNull { route -> route.declaration(this)?.actions.orEmpty().any { it in sodaMetadataActions } }
        ?: routes.firstOrNull()
}

/** Bound requests use the source which actually issued the track/song ID. */
internal fun UserApiInfo.sodaTrackRoute(song: MusicInfo): SodaRoute? {
    if (!isSodaSource(song.source)) return null
    val metadata = song.meta as? MusicInfoMetaOnline ?: return null
    if (!isValidSodaId(metadata.songId)) return null
    val origin = song.sodaTrackOrigin()
    if (origin != null) {
        return SodaRoute(origin.apiId, origin.wireSource).takeIf {
            it.declaration(this) != null
        }
    }
    // IDs emitted by the built-in catalog are known SD track IDs. A user API
    // may resolve those through its declared QS alias without reinterpreting
    // older, unscoped SD or QS imports.
    if (song.isNativeSodaTrack()) return sodaRoutes().firstOrNull {
        "musicUrl" in it.declaration(this)?.actions.orEmpty()
    }
    // A raw QS import without origin, or a damaged scoped identity, cannot be
    // resolved by rewriting its ID or trying whatever script alias is available.
    if (!song.hasUsableSodaIdentity()) return null
    // V34 and older SD entries explicitly used the sd namespace.
    return SodaRoute(id, KnownSources.SD).takeIf { it.declaration(this) != null }
}

internal enum class SodaRefKind { Playlist, Board, Tag }

internal data class SodaCatalogRef(val route: SodaRoute, val kind: SodaRefKind, val rawId: String) {
    fun encode(): String = "${PREFIX}${kind.name}_${route.wireSource}_${hex(route.apiId)}_${hex(rawId)}"

    companion object {
        private const val PREFIX = "lxsd_ref1_"

        private fun hex(value: String) = value.toByteArray(Charsets.UTF_8).joinToString("") {
            "%02x".format(it)
        }

        private fun unhex(value: String): String? {
            if (value.isEmpty() || value.length > 2048 || value.length % 2 != 0 ||
                value.any { it !in "0123456789abcdef" }) return null
            val decoded = value.chunked(2).map { it.toInt(16).toByte() }.toByteArray().toString(Charsets.UTF_8)
            return decoded.takeIf { hex(it) == value && isValidSodaId(it) }
        }

        fun decode(value: String): SodaCatalogRef? {
            if (!value.startsWith(PREFIX) || value.length > 4200) return null
            val parts = value.removePrefix(PREFIX).split('_')
            if (parts.size != 4) return null
            val kind = SodaRefKind.entries.firstOrNull { it.name == parts[0] } ?: return null
            val alias = parts[1].takeIf(::isSodaSource) ?: return null
            val apiId = unhex(parts[2]) ?: return null
            val id = unhex(parts[3]) ?: return null
            return SodaCatalogRef(SodaRoute(apiId, alias), kind, id)
        }

        fun resolve(info: UserApiInfo, value: String, kind: SodaRefKind): SodaCatalogRef? {
            if (value.startsWith(PREFIX)) {
                return decode(value)?.takeIf { it.kind == kind && it.route.declaration(info) != null }
            }
            // Legacy V34 playlist/tag/board identities belonged to explicit sd.
            // Never assume an opaque legacy number is a QS catalog ID.
            if (!isValidSodaId(value) || value.startsWith("qs_")) return null
            val sd = SodaRoute(info.id, KnownSources.SD)
            return sd.takeIf { it.declaration(info) != null }?.let { SodaCatalogRef(it, kind, value) }
        }
    }
}
