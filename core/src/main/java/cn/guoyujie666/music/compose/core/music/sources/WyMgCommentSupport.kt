package cn.guoyujie666.music.compose.core.music.sources

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.*
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Small JVM-only decoders shared by the WY/MG comment ports. */
internal object WyMgCommentSupport {
    fun JsonObject.string(key: String): String? = (get(key) as? JsonPrimitive)?.contentOrNull
    fun JsonObject.obj(key: String): JsonObject? = get(key) as? JsonObject
    fun JsonObject.array(key: String): JsonArray? = get(key) as? JsonArray
    fun JsonObject.count(key: String): Int = string(key)?.toLongOrNull()?.coerceIn(0, Int.MAX_VALUE.toLong())?.toInt() ?: 0
    fun JsonObject.flag(key: String): Boolean? = (get(key) as? JsonPrimitive)?.booleanOrNull
    fun JsonObject.id(prefix: String, vararg keys: String): String =
        keys.firstNotNullOfOrNull { string(it)?.takeIf(String::isNotBlank) } ?: (prefix + "_" +
            MessageDigest.getInstance("SHA-256").digest(toString().toByteArray(Charsets.UTF_8))
                .take(12).joinToString("") { "%02x".format(it.toInt() and 0xff) })

    fun validatePage(page: Int, limit: Int) {
        require(page >= 1) { "评论页码须大于等于 1" }
        require(limit in 1..100) { "评论每页数量须为 1..100" }
    }

    suspend fun <T> result(block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(error)
    }

    private val entity = Regex("&(#(?:x|X)[0-9a-fA-F]+|#[0-9]+|[A-Za-z]+);")
    private val namedEntities = mapOf(
        "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ",
        "hellip" to "…", "mdash" to "—", "ndash" to "–", "lsquo" to "‘", "rsquo" to "’", "ldquo" to "“", "rdquo" to "”"
    )
    private val imageTag = Regex("<img\\b[^>]*>", RegexOption.IGNORE_CASE)
    private val attribute = Regex("([\\w-]+)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>]+))")
    private fun attributes(tag: String): Map<String, String> = attribute.findAll(tag).associate {
        it.groupValues[1].lowercase(Locale.ROOT) to (it.groupValues[2].ifEmpty { it.groupValues[3] }.ifEmpty { it.groupValues[4] })
    }

    private fun entities(text: String): String = entity.replace(text) { match ->
        val value = match.groupValues[1]
        namedEntities[value] ?: if (value.startsWith("#")) {
            val number = if (value.startsWith("#x", true)) value.drop(2).toIntOrNull(16) else value.drop(1).toIntOrNull()
            number?.takeIf { Character.isValidCodePoint(it) && it !in 0xD800..0xDFFF }
                ?.let { String(Character.toChars(it)) } ?: match.value
        } else match.value
    }

    fun text(raw: String?): String {
        if (raw == null) return ""
        val withImageLabels = imageTag.replace(raw) { tag ->
            attributes(tag.value).let { it["alt"] ?: it["title"] ?: "" }
        }
        return entities(withImageLabels
            .replace(Regex("<(script|style)\\b[^>]*>.*?</\\1\\s*>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), "")
            .replace(Regex("<br\\s*/?>|</(?:p|div)\\s*>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("<[^>]+>"), ""))
    }

    fun images(item: JsonObject, content: String?): List<String> {
        val urls = linkedSetOf<String>()
        fun add(element: JsonElement?) {
            when (element) {
                is JsonPrimitive -> element.contentOrNull?.takeIf(String::isNotBlank)?.let { urls.add(entities(it)) }
                is JsonArray -> element.forEach(::add)
                is JsonObject -> listOf("url", "img", "imageUrl", "picUrl", "originUrl").firstNotNullOfOrNull {
                    element.string(it)?.takeIf(String::isNotBlank)
                }?.let { urls.add(entities(it)) }
                else -> Unit
            }
        }
        listOf("images", "pics", "pictures", "picUrls", "imageUrls", "commentPics").forEach { add(item[it]) }
        item.obj("decoration")?.get("images")?.let(::add)
        imageTag.findAll(content.orEmpty()).forEach { match ->
            val attrs = attributes(match.value)
            (attrs["data-src"] ?: attrs["src"])?.takeIf(String::isNotBlank)?.let { urls.add(entities(it)) }
        }
        return urls.toList()
    }

    fun timestamp(value: String?): Long? {
        if (value.isNullOrBlank()) return null
        value.toLongOrNull()?.let { return it }
        val input = value.trim()
        for (pattern in listOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSSXXX", "yyyy-MM-dd'T'HH:mm:ssXXX", "yyyy-MM-dd'T'HH:mm:ss.SSSZ",
            "yyyy-MM-dd'T'HH:mm:ssZ", "yyyy-MM-dd'T'HH:mm:ss.SSS", "yyyy-MM-dd'T'HH:mm:ss",
            "yyyy-MM-dd HH:mm:ss.SSS", "yyyy-MM-dd HH:mm:ss", "yyyy/MM/dd HH:mm:ss", "yyyy-MM-dd"
        )) {
            val position = java.text.ParsePosition(0)
            val parsed = SimpleDateFormat(pattern, Locale.ROOT).apply { isLenient = false }.parse(input, position)
            if (parsed != null && position.index == input.length) return parsed.time
        }
        return null
    }

    fun formattedTime(timestamp: Long?): String = timestamp?.let {
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(Date(it))
    }.orEmpty()
}
