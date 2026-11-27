package cn.guoyujie666.music.compose.core.music.sources

import cn.guoyujie666.music.compose.core.music.CommentItem
import cn.guoyujie666.music.compose.core.music.CommentResult
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.net.URLDecoder
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Small, JVM-testable value conversions shared only by the KW/KG/TX comment ports. */
internal object KwKgTxCommentSupport {
    suspend fun result(block: suspend () -> CommentResult): Result<CommentResult> = try {
        Result.success(block())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(error)
    }

    fun text(item: JsonObject, key: String): String =
        (item[key] as? JsonPrimitive)?.contentOrNull.orEmpty()

    fun optionalText(item: JsonObject, key: String): String? = text(item, key).takeIf { it.isNotBlank() }

    fun objectValue(item: JsonObject, key: String): JsonObject? = item[key] as? JsonObject

    fun objects(item: JsonObject, key: String): List<JsonObject> =
        (item[key] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()

    fun pageObjects(item: JsonObject, key: String, allowMissing: Boolean = true): List<JsonObject> {
        val value = item[key]
        if (allowMissing && (value == null || value == JsonNull)) return emptyList()
        check(value is JsonArray) { "评论响应缺少有效列表：$key" }
        return value.mapNotNull { it as? JsonObject }
    }

    fun count(item: JsonObject, key: String): Int? = text(item, key).toLongOrNull()
        ?.coerceIn(0L, Int.MAX_VALUE.toLong())?.toInt()

    fun requireCode(item: JsonObject, key: String, expected: Int, source: String) {
        check(text(item, key).toIntOrNull() == expected) {
            "$source 评论接口错误：$key=${text(item, key).ifEmpty { "missing" }}"
        }
    }

    fun buildPage(list: List<CommentItem>, total: Int?, page: Int, limit: Int): CommentResult = CommentResult(
        list = list,
        total = total ?: list.size,
        page = page,
        hasMore = list.isNotEmpty() && (total?.let { page.toLong() * limit < it } ?: (list.size >= limit))
    )

    /** Keep text/tags intact; decode entities rather than rendering HTML through Android APIs. */
    fun decodeText(value: String): String = entity.replace(value) { match ->
        val name = match.groupValues[1]
        if (name.startsWith("#")) {
            val number = if (name.startsWith("#x", true)) name.drop(2).toIntOrNull(16)
            else name.drop(1).toIntOrNull()
            number?.takeIf { Character.isValidCodePoint(it) && it !in 0xD800..0xDFFF }
                ?.let { String(Character.toChars(it)) } ?: match.value
        } else entities[name] ?: match.value
    }.replace("\\n", "\n").replace("\\r", "\r").replace("\\t", "\t")

    fun decodeImage(value: String): String = try {
        // decodeURIComponent in the upstream does not turn a literal '+' into a space.
        URLDecoder.decode(value.replace("+", "%2B"), "UTF-8")
    } catch (_: IllegalArgumentException) {
        value
    }

    fun images(item: JsonObject, key: String): List<String> = when (val raw = item[key]) {
        is JsonPrimitive -> raw.contentOrNull?.takeIf { it.isNotBlank() }?.let { listOf(decodeImage(it)) }.orEmpty()
        is JsonArray -> raw.mapNotNull { image ->
            when (image) {
                is JsonPrimitive -> image.contentOrNull
                is JsonObject -> optionalText(image, "url") ?: optionalText(image, "Url")
                else -> null
            }?.takeIf { it.isNotBlank() }?.let(::decodeImage)
        }
        else -> emptyList()
    }

    fun timestamp(value: String): Long? {
        value.toLongOrNull()?.takeIf { it > 0L }?.let {
            return if (it < 100_000_000_000L) it * 1_000L else it
        }
        if (value.isBlank()) return null
        for (pattern in listOf("yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd'T'HH:mm:ss.SSSXXX", "yyyy-MM-dd'T'HH:mm:ssXXX")) {
            val position = ParsePosition(0)
            val parsed = SimpleDateFormat(pattern, Locale.ROOT).apply { isLenient = false }.parse(value, position)
            if (parsed != null && position.index == value.length) return parsed.time
        }
        return null
    }

    fun displayTime(timestamp: Long?, fallback: String = ""): String = timestamp?.let {
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(Date(it))
    } ?: fallback

    private val entity = Regex("&(#(?:[xX][0-9a-fA-F]+|[0-9]+)|[A-Za-z][A-Za-z0-9]+);")
    private val entities = mapOf(
        "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ",
        "AMP" to "&", "LT" to "<", "GT" to ">", "QUOT" to "\"",
        "lsquo" to "‘", "rsquo" to "’", "ldquo" to "“", "rdquo" to "”", "hellip" to "…",
        "ndash" to "–", "mdash" to "—", "middot" to "·", "bull" to "•", "copy" to "©",
        "reg" to "®", "trade" to "™", "laquo" to "«", "raquo" to "»", "times" to "×",
        "divide" to "÷", "yen" to "¥", "euro" to "€", "pound" to "£", "cent" to "¢",
        "hearts" to "♥", "clubs" to "♣", "diams" to "♦", "spades" to "♠"
    )
}
