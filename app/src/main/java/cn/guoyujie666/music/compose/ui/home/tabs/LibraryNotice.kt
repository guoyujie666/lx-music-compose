package cn.guoyujie666.music.compose.ui.home.tabs

import java.net.URI
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

internal data class LicenseNotice(val name: String, val content: String?, val url: String?)

internal data class LibraryNotice(
    val id: String,
    val name: String,
    val version: String?,
    val description: String?,
    val url: String?,
    val licenses: List<LicenseNotice>,
) {
    val coordinates = listOfNotNull(id, version).joinToString(":")
    val licenseLabel = licenses.joinToString(" · ") { it.name }.ifBlank { "未声明许可证" }
    fun matches(query: String) = name.contains(query, true) || coordinates.contains(query, true) ||
        licenseLabel.contains(query, true)
}

private fun JsonObject.field(key: String) = (get(key) as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

private fun String?.webUrl() = this?.takeIf {
    val uri = runCatching { URI(it) }.getOrNull() ?: return@takeIf false
    uri.scheme in setOf("http", "https") && uri.host != null && uri.userInfo == null
}

internal fun parseLibraryNotices(data: String): List<LibraryNotice> {
    val root = Json.parseToJsonElement(data).jsonObject
    val licenses = (root["licenses"] as? JsonObject).orEmpty().mapValues { (id, value) ->
        val license = value as? JsonObject
        LicenseNotice(license?.field("name") ?: id, license?.field("content"), license?.field("url").webUrl())
    }
    return (root["libraries"] as? JsonArray).orEmpty().mapNotNull { element ->
        val item = element as? JsonObject ?: return@mapNotNull null
        val id = item.field("uniqueId") ?: return@mapNotNull null
        LibraryNotice(
            id, item.field("name") ?: id.substringAfterLast(':'), item.field("artifactVersion"), item.field("description"),
            item.field("website").webUrl() ?: (item["scm"] as? JsonObject)?.field("url").webUrl(),
            (item["licenses"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                .distinct().map { licenses[it] ?: LicenseNotice(it, null, null) },
        )
    }.distinctBy { it.id }.sortedBy { it.name.lowercase() }
}
