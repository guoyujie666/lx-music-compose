package cn.guoyujie666.music.compose.core.music.sources

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

internal fun JsonObject.searchText(vararg fields: String): String? = fields.firstNotNullOfOrNull { key ->
    (get(key) as? JsonPrimitive)?.contentOrNull?.trim()?.takeUnless { it.isEmpty() || it == "null" }
}

// Wear does not allow cleartext requests. These search CDNs also serve the same paths over TLS.
internal fun String?.searchCover(): String? {
    val url = this?.trim() ?: return null
    return when {
        url.startsWith("https://") -> url
        url.startsWith("http://") -> "https:" + url.removePrefix("http:")
        url.startsWith("//") -> "https:$url"
        else -> null
    }
}
