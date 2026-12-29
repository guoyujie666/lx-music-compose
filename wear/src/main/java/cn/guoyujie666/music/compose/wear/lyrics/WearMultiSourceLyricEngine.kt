package cn.guoyujie666.music.compose.wear.lyrics

import cn.guoyujie666.music.compose.core.model.LyricInfo
import cn.guoyujie666.music.compose.core.model.MusicInfo
import io.ktor.client.HttpClient
import io.ktor.client.request.forms.FormDataContent
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.http.contentType
import java.io.ByteArrayOutputStream
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Base64
import java.util.TreeMap
import java.util.zip.Inflater
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * Online lyric providers adapted from Lyrico-WearOS for unified Wear OS playback & download lyrics.
 */
internal enum class WearLyricProvider(val id: String, val displayName: String, val bonus: Int) {
    NETEASE("wy", "网易云", 4),
    QQ("tx", "QQ音乐", 3),
    KUGOU("kg", "酷狗", 2),
    KUWO("kw", "酷我", 1),
    LRCLIB("lrclib", "LRCLIB", 0),
    ;

    companion object {
        fun fromId(id: String?): WearLyricProvider? = entries.firstOrNull { it.id == id }
    }
}

internal data class WearLyricCandidate(
    val id: String,
    val rawId: String,
    val provider: WearLyricProvider,
    val title: String,
    val artist: String,
    val album: String = "",
    val durationMs: Long = 0L,
    val score: Int = 0,
    val meta: Map<String, String> = emptyMap(),
)

internal data class WearLyricMatchVariant(
    val title: String,
    val artist: String,
    val durationMs: Long,
)

internal data class WearLyricParsedQuery(
    val primaryKeyword: String,
    val variants: List<WearLyricMatchVariant>,
)

/**
 * Pure lyric parsing, decryption (Kugou KRC), word-timing conversion (YRC/KRC -> lxlyric),
 * and translation timestamp alignment adapted from Lyrico-WearOS.
 */
internal object WearLyricProcessor {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val KUGOU_KRC_KEY = intArrayOf(
        64, 71, 97, 119, 94, 50, 116, 71,
        81, 54, 49, 45, 206, 210, 110, 105,
    )

    private val RICH_JSON_LINE_RE = Regex("^\\s*\\{\"t\"\\s*:")
    private val LRC_TAG_EXACT_RE = Regex("^\\[(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?\\]$")
    private val LRC_TAG_GLOBAL_RE = Regex("\\[\\d{1,3}:\\d{2}(?:[.:]\\d{1,3})?\\]")
    private val LRC_LINE_WITH_TAGS_RE = Regex("^((?:\\[\\d{1,3}:\\d{2}(?:[.:]\\d{1,3})?\\]\\s*)+)(.*)$")
    private val META_TAG_LINE_RE = Regex("^\\[[a-z]{2,6}:[^\\]]*\\]$", RegexOption.IGNORE_CASE)
    private val HAS_TIMESTAMP_CONTENT_RE = Regex("\\[\\d{1,3}:\\d{2}(?:[.:]\\d{1,3})?\\].+")
    private val YRC_LINE_RE = Regex("^\\[(\\d+),(\\d+)\\](.*)$")
    private val YRC_TOKEN_RE = Regex("\\((\\d+),(\\d+),\\d+\\)([^(]*)")
    private val KRC_LINE_RE = Regex("^\\[(\\d+),(\\d+)\\](.*)$")
    private val KRC_TOKEN_RE = Regex("<(\\d+),(\\d+),\\d+>([^<]*)")
    private val KRC_LANG_RE = Regex("^\\[language:([^\\]]+)\\]", RegexOption.MULTILINE)
    private val LRC_TIME_RE = Regex("\\[\\d{1,3}:\\d{2}")
    private val BASE64_LIKE_RE = Regex("^[A-Za-z0-9+/=\\r\\n]+$")
    private val CJK_RE = Regex("[\\u4e00-\\u9fff]")
    private val KANA_HANGUL_RE = Regex("[\\u3040-\\u30ff\\uac00-\\ud7af]")
    private val LATIN_RE = Regex("[A-Za-z]")
    private val NON_ALNUM_BASE64_RE = Regex("[^A-Za-z0-9+/=]")

    fun md5Hex(text: String): String {
        val digest = MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) {
            sb.append(String.format("%02x", b.toInt() and 0xff))
        }
        return sb.toString()
    }

    fun base64DecodeBytes(input: String?): ByteArray {
        if (input.isNullOrBlank()) return ByteArray(0)
        val clean = input.replace(NON_ALNUM_BASE64_RE, "")
        if (clean.isEmpty()) return ByteArray(0)
        return try {
            Base64.getDecoder().decode(clean)
        } catch (_: Throwable) {
            ByteArray(0)
        }
    }

    fun base64DecodeUtf8(input: String?): String {
        val bytes = base64DecodeBytes(input)
        if (bytes.isEmpty()) return ""
        val text = String(bytes, Charsets.UTF_8)
        return if (text.isNotEmpty() && text[0] == '\uFEFF') text.substring(1) else text
    }

    fun decodeKugouKrc(base64Content: String?): String? {
        val raw = base64DecodeBytes(base64Content)
        if (raw.size < 10) return null
        if (raw[0].toInt() != 0x6b || raw[1].toInt() != 0x72 || raw[2].toInt() != 0x63 || raw[3].toInt() != 0x31) {
            return null
        }
        val xored = ByteArray(raw.size - 4)
        for (i in xored.indices) {
            xored[i] = ((raw[i + 4].toInt() and 0xff) xor KUGOU_KRC_KEY[i and 15]).toByte()
        }
        val inflated = inflateZlib(xored) ?: return null
        if (inflated.isEmpty()) return null
        var text = String(inflated, Charsets.UTF_8)
        if (text.isNotEmpty() && text[0] == '\uFEFF') text = text.substring(1)
        return text
    }

    fun inflateZlib(src: ByteArray): ByteArray? {
        if (src.size < 6) return null
        val inflater = Inflater()
        return try {
            inflater.setInput(src)
            val out = ByteArrayOutputStream()
            val buf = ByteArray(4096)
            var total = 0
            val maxOut = 4 * 1024 * 1024
            while (!inflater.finished()) {
                val count = inflater.inflate(buf)
                if (count > 0) {
                    total += count
                    if (total > maxOut) return null
                    out.write(buf, 0, count)
                } else {
                    if (inflater.needsInput() || inflater.needsDictionary()) break
                }
            }
            out.toByteArray()
        } catch (_: Throwable) {
            null
        } finally {
            inflater.end()
        }
    }

    fun decodeHtmlEntities(text: String?): String {
        if (text.isNullOrEmpty()) return ""
        return text
            .replace("&apos;", "'")
            .replace("&#39;", "'")
            .replace("&#x27;", "'", ignoreCase = true)
            .replace("&quot;", "\"")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
    }

    fun formatLrcTime(ms: Long): String {
        val safe = max(0L, ms)
        val totalCs = safe / 10L
        val cs = totalCs % 100L
        val totalSec = totalCs / 100L
        val sec = totalSec % 60L
        val min = totalSec / 60L
        val mm = if (min < 10) "0$min" else min.toString()
        val ss = if (sec < 10) "0$sec" else sec.toString()
        val xx = if (cs < 10) "0$cs" else cs.toString()
        return "[$mm:$ss.$xx]"
    }

    fun parseLrcTagMs(tag: String): Long? {
        val m = LRC_TAG_EXACT_RE.matchEntire(tag.trim()) ?: return null
        val min = m.groupValues[1].toLongOrNull() ?: return null
        val sec = m.groupValues[2].toLongOrNull() ?: return null
        val frac = m.groupValues[3]
        val ms = when (frac.length) {
            0 -> 0L
            1 -> (frac.toLongOrNull() ?: 0L) * 100L
            2 -> (frac.toLongOrNull() ?: 0L) * 10L
            else -> frac.take(3).toLongOrNull() ?: 0L
        }
        return min * 60_000L + sec * 1_000L + ms
    }

    fun cleanLrcText(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val decoded = decodeHtmlEntities(raw.replace("\r\n", "\n").replace("\r", "\n"))
        val lines = mutableListOf<String>()
        for (line in decoded.split("\n")) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue
            if (RICH_JSON_LINE_RE.containsMatchIn(trimmed)) continue
            lines.add(trimmed)
        }
        return lines.joinToString("\n").trim()
    }

    fun hasTimestampedContent(lrc: String?): Boolean =
        !lrc.isNullOrBlank() && HAS_TIMESTAMP_CONTENT_RE.containsMatchIn(lrc)

    /**
     * Checks whether the lyrics are predominantly foreign (English/Japanese/Korean) and likely
     * benefit from bilingual Chinese translation.
     */
    fun isPredominantlyForeign(lrc: String?): Boolean {
        if (lrc.isNullOrBlank()) return false
        var cjk = 0
        var foreign = 0
        for (raw in lrc.split("\n")) {
            val stripped = raw
                .replace(LRC_TAG_GLOBAL_RE, "")
                .replace(META_TAG_LINE_RE, "")
                .trim()
            if (stripped.isEmpty()) continue
            if (KANA_HANGUL_RE.containsMatchIn(stripped)) {
                foreign += 4
            }
            cjk += CJK_RE.findAll(stripped).count()
            foreign += LATIN_RE.findAll(stripped).count()
        }
        return foreign >= 30 && foreign > cjk * 3
    }

    fun alignTranslationTimestamps(lrc: String, translated: String): String {
        val lrcTags = mutableListOf<Pair<Long, String>>()
        for (rawLine in lrc.split("\n")) {
            val line = rawLine.trim()
            val m = LRC_LINE_WITH_TAGS_RE.matchEntire(line) ?: continue
            if (m.groupValues[2].trim().isEmpty()) continue
            for (tagMatch in LRC_TAG_GLOBAL_RE.findAll(m.groupValues[1])) {
                val tag = tagMatch.value
                val ms = parseLrcTagMs(tag)
                if (ms != null) lrcTags.add(ms to tag)
            }
        }
        if (lrcTags.isEmpty()) return translated
        val exactSet = lrcTags.map { it.first }.toHashSet()

        return translated.split("\n").mapNotNull { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty() || META_TAG_LINE_RE.matches(line)) return@mapNotNull null
            val m = LRC_LINE_WITH_TAGS_RE.matchEntire(line) ?: return@mapNotNull null
            val body = m.groupValues[2].trim()
            if (body.isEmpty() || body == "//" || body == "/") return@mapNotNull null

            val tags = LRC_TAG_GLOBAL_RE.findAll(m.groupValues[1]).map { tagMatch ->
                val tag = tagMatch.value
                val ms = parseLrcTagMs(tag)
                if (ms == null || ms in exactSet) {
                    tag
                } else {
                    var best: String? = null
                    var bestDiff = 220L
                    for ((candMs, candTag) in lrcTags) {
                        val diff = abs(candMs - ms)
                        if (diff < bestDiff) {
                            bestDiff = diff
                            best = candTag
                        }
                    }
                    best ?: tag
                }
            }.joinToString("")
            tags + body
        }.joinToString("\n")
    }

    /**
     * Converts Netease YRC (`[lineStart,lineDur](wordStart,wordDur,0)text`) into
     * standard LRC + LX word-timed `lxlyric` (`[mm:ss.xx]<relStart,dur>text`).
     */
    fun convertYrcToLrcAndLx(yrcRaw: String?): Pair<String, String>? {
        if (yrcRaw.isNullOrBlank()) return null
        val standardOut = mutableListOf<String>()
        val lxOut = mutableListOf<String>()

        for (rawLine in yrcRaw.replace("\r\n", "\n").split("\n")) {
            val line = rawLine.trim()
            if (line.isEmpty() || RICH_JSON_LINE_RE.containsMatchIn(line)) continue
            val m = YRC_LINE_RE.matchEntire(line) ?: continue
            val lineStart = m.groupValues[1].toLongOrNull() ?: continue
            val body = m.groupValues[3]
            val tokens = YRC_TOKEN_RE.findAll(body).toList()
            if (tokens.isEmpty()) continue

            val tag = formatLrcTime(lineStart)
            val plainSb = StringBuilder()
            val lxSb = StringBuilder(tag)
            for (tok in tokens) {
                val wordStart = tok.groupValues[1].toLongOrNull() ?: lineStart
                val wordDur = (tok.groupValues[2].toLongOrNull() ?: 0L).coerceAtLeast(1L)
                val text = tok.groupValues[3]
                if (text.isEmpty()) continue
                val relStart = (wordStart - lineStart).coerceAtLeast(0L)
                plainSb.append(text)
                lxSb.append('<').append(relStart).append(',').append(wordDur).append('>').append(text)
            }
            val plain = plainSb.toString().trim()
            if (plain.isNotEmpty()) {
                standardOut.add("$tag$plain")
                lxOut.add(lxSb.toString())
            }
        }
        if (standardOut.size < 2) return null
        return standardOut.joinToString("\n") to lxOut.joinToString("\n")
    }

    /**
     * Converts decrypted Kugou KRC into a full [LyricInfo] with `lyric`, `tlyric`, `rlyric`, and `lxlyric`.
     */
    fun convertKrcToLyricInfo(krcText: String?): LyricInfo? {
        if (krcText.isNullOrBlank()) return null
        val text = krcText.replace("\r\n", "\n").replace("\r", "\n")

        var transLines: List<String>? = null
        var romaLines: List<String>? = null

        val langMatch = KRC_LANG_RE.find(text)
        if (langMatch != null) {
            val decoded = base64DecodeUtf8(langMatch.groupValues[1].trim())
            val langObj = parseJsonObject(decoded)
            val contentArr = langObj?.get("content")?.asArrayOrNull()
            if (contentArr != null) {
                for (elem in contentArr) {
                    val obj = elem.asObjectOrNull() ?: continue
                    val type = obj["type"]?.asIntOrNull() ?: -1
                    val lyricContent = obj["lyricContent"]?.asArrayOrNull() ?: continue
                    val lines = lyricContent.map { rowElem ->
                        val rowArr = rowElem.asArrayOrNull()
                        if (rowArr != null) {
                            rowArr.mapNotNull { it.asStringOrNull() }.joinToString("").trim()
                        } else {
                            rowElem.asStringOrNull()?.trim().orEmpty()
                        }
                    }
                    when (type) {
                        1 -> if (transLines == null) transLines = lines
                        0 -> if (romaLines == null) romaLines = lines
                    }
                }
            }
        }

        val standardOut = mutableListOf<String>()
        val lxOut = mutableListOf<String>()
        val transOut = mutableListOf<String>()
        val romaOut = mutableListOf<String>()
        var lineIdx = 0

        for (rawLine in text.split("\n")) {
            val line = rawLine.trim()
            if (line.isEmpty() || META_TAG_LINE_RE.matches(line)) continue
            val m = KRC_LINE_RE.matchEntire(line) ?: continue
            val lineStart = m.groupValues[1].toLongOrNull() ?: continue
            val body = m.groupValues[3]
            val currentIdx = lineIdx++

            val tokens = KRC_TOKEN_RE.findAll(body).toList()
            if (tokens.isEmpty()) continue

            val tag = formatLrcTime(lineStart)
            val plainSb = StringBuilder()
            val lxSb = StringBuilder(tag)
            for (tok in tokens) {
                val relStart = (tok.groupValues[1].toLongOrNull() ?: 0L).coerceAtLeast(0L)
                val wordDur = (tok.groupValues[2].toLongOrNull() ?: 0L).coerceAtLeast(1L)
                val word = tok.groupValues[3]
                if (word.isEmpty()) continue
                plainSb.append(word)
                lxSb.append('<').append(relStart).append(',').append(wordDur).append('>').append(word)
            }
            val plain = plainSb.toString().trim()
            if (plain.isEmpty()) continue
            standardOut.add("$tag$plain")
            lxOut.add(lxSb.toString())

            transLines?.getOrNull(currentIdx)?.takeIf { it.isNotEmpty() && it != "//" && it != "/" }?.let {
                transOut.add("$tag$it")
            }
            romaLines?.getOrNull(currentIdx)?.takeIf { it.isNotEmpty() && it != "//" && it != "/" }?.let {
                romaOut.add("$tag$it")
            }
        }

        if (standardOut.size < 2) return null
        return LyricInfo(
            lyric = standardOut.joinToString("\n"),
            tlyric = transOut.joinToString("\n").ifBlank { null },
            rlyric = romaOut.joinToString("\n").ifBlank { null },
            lxlyric = lxOut.joinToString("\n").ifBlank { null },
        )
    }

    fun parseNeteaseLyricJson(body: String): LyricInfo? {
        val root = parseJsonObject(body) ?: return null
        if (root["code"]?.asIntOrNull() != 200) return null

        val yrcRaw = root["yrc"]?.asObjectOrNull()?.get("lyric")?.asStringOrNull()
        val yrcConverted = convertYrcToLrcAndLx(yrcRaw)
        val lineLrc = cleanLrcText(root["lrc"]?.asObjectOrNull()?.get("lyric")?.asStringOrNull())
        val baseLrc = yrcConverted?.first ?: lineLrc
        if (baseLrc.isBlank()) return null

        val rawTrans = if (yrcConverted != null) {
            root["ytlrc"]?.asObjectOrNull()?.get("lyric")?.asStringOrNull()?.takeIf { it.isNotBlank() }
                ?: root["tlyric"]?.asObjectOrNull()?.get("lyric")?.asStringOrNull()
        } else {
            root["tlyric"]?.asObjectOrNull()?.get("lyric")?.asStringOrNull()
        }
        val rawRoma = if (yrcConverted != null) {
            root["yromalrc"]?.asObjectOrNull()?.get("lyric")?.asStringOrNull()?.takeIf { it.isNotBlank() }
                ?: root["romalrc"]?.asObjectOrNull()?.get("lyric")?.asStringOrNull()
        } else {
            root["romalrc"]?.asObjectOrNull()?.get("lyric")?.asStringOrNull()
        }

        val cleanTrans = cleanLrcText(rawTrans)
        val alignedTrans = if (cleanTrans.isNotEmpty() && hasTimestampedContent(cleanTrans)) {
            alignTranslationTimestamps(baseLrc, cleanTrans).ifBlank { null }
        } else null

        val cleanRoma = cleanLrcText(rawRoma)
        val alignedRoma = if (cleanRoma.isNotEmpty() && hasTimestampedContent(cleanRoma)) {
            alignTranslationTimestamps(baseLrc, cleanRoma).ifBlank { null }
        } else null

        return LyricInfo(
            lyric = baseLrc,
            tlyric = alignedTrans,
            rlyric = alignedRoma,
            lxlyric = yrcConverted?.second,
        )
    }

    fun maybeDecodeQqText(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val trimmed = raw.trim()
        if (LRC_TIME_RE.containsMatchIn(trimmed) || trimmed.contains("\n")) {
            return trimmed
        }
        if (trimmed.length >= 16 && BASE64_LIKE_RE.matches(trimmed)) {
            val decoded = base64DecodeUtf8(trimmed)
            if (decoded.isNotEmpty() && (LRC_TIME_RE.containsMatchIn(decoded) || decoded.contains("\n"))) {
                return decoded
            }
        }
        return trimmed
    }

    fun parseQqLyricJson(body: String): LyricInfo? {
        val root = parseJsonObject(body) ?: return null
        val retcode = root["retcode"]?.asIntOrNull()
        if (retcode != null && retcode != 0) return null
        val orig = cleanLrcText(maybeDecodeQqText(root["lyric"]?.asStringOrNull()))
        if (orig.isBlank()) return null
        val rawTrans = cleanLrcText(maybeDecodeQqText(root["trans"]?.asStringOrNull()))
        val alignedTrans = if (rawTrans.isNotEmpty() && hasTimestampedContent(rawTrans)) {
            alignTranslationTimestamps(orig, rawTrans).ifBlank { null }
        } else null
        return LyricInfo(lyric = orig, tlyric = alignedTrans)
    }

    fun parseKuwoLyricJson(body: String): LyricInfo? {
        val root = parseJsonObject(body) ?: return null
        val list = root["data"]?.asObjectOrNull()?.get("lrclist")?.asArrayOrNull() ?: return null
        if (list.isEmpty()) return null

        val entries = mutableListOf<Pair<Long, String>>()
        for (elem in list) {
            val obj = elem.asObjectOrNull() ?: continue
            val timeSec = obj["time"]?.asStringOrNull()?.toDoubleOrNull()
                ?: obj["time"]?.asDoubleOrNull() ?: continue
            val text = decodeHtmlEntities(obj["lineLyric"]?.asStringOrNull()).trim()
            if (text.isEmpty()) continue
            entries.add((timeSec * 1000.0).roundToLong().coerceAtLeast(0L) to text)
        }
        if (entries.size < 2) return null

        // Detect interleaved Kuwo bilingual pairs (foreign line followed by CJK line within 250ms)
        val origOut = mutableListOf<String>()
        val transOut = mutableListOf<String>()
        var i = 0
        while (i < entries.size) {
            val (t1, s1) = entries[i]
            val next = entries.getOrNull(i + 1)
            if (next != null && abs(next.first - t1) <= 250L && isForeignLine(s1) && isCjkOnlyLine(next.second)) {
                val tag = formatLrcTime(t1)
                origOut.add("$tag$s1")
                transOut.add("$tag${next.second}")
                i += 2
            } else {
                origOut.add("${formatLrcTime(t1)}$s1")
                i += 1
            }
        }
        return LyricInfo(
            lyric = origOut.joinToString("\n"),
            tlyric = transOut.joinToString("\n").ifBlank { null },
        )
    }

    private fun isCjkOnlyLine(s: String): Boolean {
        if (KANA_HANGUL_RE.containsMatchIn(s)) return false
        val cjk = CJK_RE.findAll(s).count()
        val foreign = LATIN_RE.findAll(s).count()
        return cjk >= 2 && cjk > foreign * 2
    }

    private fun isForeignLine(s: String): Boolean {
        if (KANA_HANGUL_RE.findAll(s).count() >= 2) return true
        val cjk = CJK_RE.findAll(s).count()
        val foreign = LATIN_RE.findAll(s).count()
        return foreign >= 3 && foreign > cjk * 2
    }

    internal fun parseJsonObject(body: String): JsonObject? =
        runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()

    internal fun parseJsonArray(body: String): JsonArray? =
        runCatching { json.parseToJsonElement(body).jsonArray }.getOrNull()

    internal fun JsonElement.asObjectOrNull(): JsonObject? = this as? JsonObject
    internal fun JsonElement.asArrayOrNull(): JsonArray? = this as? JsonArray
    internal fun JsonElement.asStringOrNull(): String? = (this as? JsonPrimitive)?.contentOrNull
    internal fun JsonElement.asIntOrNull(): Int? = (this as? JsonPrimitive)?.intOrNull
    internal fun JsonElement.asLongOrNull(): Long? = (this as? JsonPrimitive)?.longOrNull
    internal fun JsonElement.asDoubleOrNull(): Double? = (this as? JsonPrimitive)?.doubleOrNull
    internal fun JsonElement.asBooleanOrNull(): Boolean? = (this as? JsonPrimitive)?.booleanOrNull
}

/**
 * Song candidate scoring & ranking adapted from Lyrico-WearOS `SongMatcher`.
 */
internal object WearLyricSongMatcher {
    private val BRACKET_RE = Regex("[(\\[（【][^)\\]）】]{1,40}[)\\]）】]")
    private val SPACE_RE = Regex("\\s+")
    private val COMPACT_DROP_RE = Regex("[^a-z0-9\\u4e00-\\u9fff\\u3040-\\u30ff\\uac00-\\ud7af]")
    private val TOKEN_SPLIT_RE = Regex("[^a-z0-9\\u4e00-\\u9fff\\u3040-\\u30ff\\uac00-\\ud7af]+")
    private val ARTIST_FEAT_SEP_RE = Regex("\\b(?:feat\\.?|ft\\.?|featuring|with|x)\\b", RegexOption.IGNORE_CASE)
    private val ARTIST_SPLIT_RE = Regex("[/,&、;+]")

    fun normalizeKey(s: String?): String =
        s.orEmpty()
            .lowercase()
            .replace('’', '\'')
            .replace('‘', '\'')
            .replace(SPACE_RE, " ")
            .trim()

    fun compactKey(s: String?): String = normalizeKey(s).replace(COMPACT_DROP_RE, "")

    fun stripTitleBrackets(title: String): String =
        title.replace(BRACKET_RE, " ").replace(SPACE_RE, " ").trim()

    fun extractQualifiers(title: String?): Set<String> {
        val lower = normalizeKey(title)
        val out = mutableSetOf<String>()
        if (Regex("\\b(live|concert|现场|演唱会)\\b").containsMatchIn(lower) || lower.contains("现场")) out.add("live")
        if (Regex("\\b(remix|mix|bootleg|mashup)\\b").containsMatchIn(lower)) out.add("remix")
        if (Regex("\\b(instrumental|inst\\.?|伴奏|纯音乐|off vocal)\\b").containsMatchIn(lower) || lower.contains("伴奏")) out.add("instrumental")
        if (Regex("\\b(acoustic|unplugged|原声|木吉他)\\b").containsMatchIn(lower)) out.add("acoustic")
        if (Regex("\\b(dj|club)\\b").containsMatchIn(lower)) out.add("dj")
        if (Regex("\\b(sped up|speed up|slowed|nightcore|加速|降调)\\b").containsMatchIn(lower)) out.add("sped")
        return out
    }

    fun splitArtists(artistStr: String?): List<String> {
        if (artistStr.isNullOrBlank()) return emptyList()
        return normalizeKey(artistStr)
            .replace(ARTIST_FEAT_SEP_RE, "/")
            .split(ARTIST_SPLIT_RE)
            .map(::compactKey)
            .filter { it.isNotEmpty() }
            .distinct()
    }

    fun parseQuery(title: String, artist: String, durationMs: Long = 0L): WearLyricParsedQuery {
        val cleanTitle = title.trim()
        val cleanArtist = artist.trim()
        val variants = mutableListOf<WearLyricMatchVariant>()
        if (cleanTitle.isNotEmpty()) {
            variants.add(WearLyricMatchVariant(cleanTitle, cleanArtist, durationMs))
            val stripped = stripTitleBrackets(cleanTitle)
            if (stripped.isNotEmpty() && stripped != cleanTitle) {
                variants.add(WearLyricMatchVariant(stripped, cleanArtist, durationMs))
            }
        }
        val primary = listOf(stripTitleBrackets(cleanTitle).ifEmpty { cleanTitle }, cleanArtist)
            .filter { it.isNotBlank() }
            .joinToString(" ")
            .trim()
        return WearLyricParsedQuery(primaryKeyword = primary, variants = variants)
    }

    fun tokenOverlapRatio(a: String?, b: String?): Double {
        val ta = normalizeKey(a).split(TOKEN_SPLIT_RE).filter { it.isNotEmpty() }.toSet()
        val tb = normalizeKey(b).split(TOKEN_SPLIT_RE).filter { it.isNotEmpty() }.toSet()
        if (ta.isEmpty() || tb.isEmpty()) return 0.0
        val hit = ta.count { it in tb }
        return (2.0 * hit) / (ta.size + tb.size)
    }

    fun scoreSingleVariant(query: WearLyricMatchVariant, candidate: WearLyricCandidate, sourceBonus: Int = 0): Int {
        val qTitleFull = normalizeKey(query.title)
        val cTitleFull = normalizeKey(candidate.title)
        if (qTitleFull.isEmpty() || cTitleFull.isEmpty()) return -100

        val qBase = stripTitleBrackets(qTitleFull)
        val cBase = stripTitleBrackets(cTitleFull)
        val qCompact = compactKey(qBase.ifEmpty { qTitleFull })
        val cCompact = compactKey(cBase.ifEmpty { cTitleFull })

        val titleScore = when {
            compactKey(qTitleFull) == compactKey(cTitleFull) -> 45
            qCompact.isNotEmpty() && qCompact == cCompact -> 42
            qCompact.isNotEmpty() && cCompact.isNotEmpty() && (cCompact.contains(qCompact) || qCompact.contains(cCompact)) -> {
                val ratio = min(qCompact.length, cCompact.length).toDouble() / max(qCompact.length, cCompact.length)
                (24.0 + 14.0 * ratio).roundToInt()
            }
            else -> {
                val overlap = tokenOverlapRatio(qBase.ifEmpty { qTitleFull }, cBase.ifEmpty { cTitleFull })
                (overlap * 30.0).roundToInt()
            }
        }
        if (titleScore < 15) return -50

        val qArtists = splitArtists(query.artist)
        val cArtists = splitArtists(candidate.artist)
        val artistScore = when {
            qArtists.isEmpty() -> 20
            cArtists.isEmpty() -> 0
            else -> {
                val matched = qArtists.count { qa ->
                    cArtists.any { ca -> ca == qa || ca.contains(qa) || qa.contains(ca) }
                }
                when {
                    matched == qArtists.size && matched == cArtists.size -> 35
                    matched > 0 -> {
                        val recall = matched.toDouble() / qArtists.size
                        val precision = matched.toDouble() / cArtists.size
                        (14.0 + 19.0 * ((2.0 * recall * precision) / (recall + precision))).roundToInt()
                    }
                    else -> -20
                }
            }
        }

        val qQuals = extractQualifiers(query.title)
        val cQuals = extractQualifiers(candidate.title)
        var qualScore = 10
        for (tag in cQuals) {
            if (tag !in qQuals) {
                qualScore -= if (tag == "instrumental" || tag == "remix" || tag == "sped") 28 else 16
            }
        }
        for (tag in qQuals) {
            if (tag !in cQuals) qualScore -= 12
        }

        var durationScore = 0
        val qDur = query.durationMs
        val cDur = candidate.durationMs
        if (qDur > 5_000L && cDur > 5_000L) {
            val diffSec = abs(qDur - cDur) / 1000.0
            durationScore = when {
                diffSec <= 2.5 -> 10
                diffSec <= 6.0 -> 5
                diffSec <= 12.0 -> 0
                else -> -15
            }
        }

        return titleScore + artistScore + qualScore + durationScore + sourceBonus
    }

    fun scoreCandidate(parsedQuery: WearLyricParsedQuery, candidate: WearLyricCandidate): Int {
        var best = Int.MIN_VALUE
        for (variant in parsedQuery.variants) {
            val score = scoreSingleVariant(variant, candidate, candidate.provider.bonus)
            if (score > best) best = score
        }
        return if (best == Int.MIN_VALUE) 0 else best
    }
}

@Singleton
internal class WearMultiSourceLyricEngine @Inject constructor(
    private val httpClient: HttpClient,
) {
    private val kugouMid by lazy { WearLyricProcessor.md5Hex("lx-wear-lyric-device") }

    suspend fun searchCandidates(
        keyword: String,
        referenceTitle: String = "",
        referenceArtist: String = "",
        durationMs: Long = 0L,
        providers: List<WearLyricProvider> = WearLyricProvider.entries,
        limitPerSource: Int = 5,
    ): List<WearLyricCandidate> = withContext(Dispatchers.IO) {
        val trimmed = keyword.trim()
        if (trimmed.isEmpty()) return@withContext emptyList()
        val parsedQuery = if (referenceTitle.isNotBlank()) {
            WearLyricSongMatcher.parseQuery(referenceTitle, referenceArtist, durationMs)
        } else {
            WearLyricSongMatcher.parseQuery(trimmed, "", durationMs)
        }

        val all = coroutineScope {
            providers.map { provider ->
                async {
                    try {
                        withTimeoutOrNull(SOURCE_TIMEOUT_MS) {
                            when (provider) {
                                WearLyricProvider.NETEASE -> searchNetease(trimmed, limitPerSource)
                                WearLyricProvider.QQ -> searchQq(trimmed, limitPerSource)
                                WearLyricProvider.KUGOU -> searchKugou(trimmed, limitPerSource)
                                WearLyricProvider.KUWO -> searchKuwo(trimmed, limitPerSource)
                                WearLyricProvider.LRCLIB -> searchLrclib(trimmed, limitPerSource)
                            }
                        }.orEmpty()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        emptyList()
                    }
                }
            }.awaitAll().flatten()
        }

        all.map { cand ->
            cand.copy(score = WearLyricSongMatcher.scoreCandidate(parsedQuery, cand))
        }
            .distinctBy { it.id }
            .sortedByDescending { it.score }
            .take(24)
    }

    suspend fun fetchLyricInfo(candidate: WearLyricCandidate): LyricInfo? = withContext(Dispatchers.IO) {
        try {
            withTimeoutOrNull(LYRIC_FETCH_TIMEOUT_MS) {
                when (candidate.provider) {
                    WearLyricProvider.NETEASE -> fetchNeteaseLyric(candidate)
                    WearLyricProvider.QQ -> fetchQqLyric(candidate)
                    WearLyricProvider.KUGOU -> fetchKugouLyric(candidate)
                    WearLyricProvider.KUWO -> fetchKuwoLyric(candidate)
                    WearLyricProvider.LRCLIB -> fetchLrclibLyric(candidate)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Auto-resolves a high-confidence lyric (preferring bilingual translation) across Netease & QQ
     * when the song's primary source has no lyrics or lacks translation for a foreign-language song.
     */
    suspend fun autoResolveBest(
        song: MusicInfo,
        requireTranslation: Boolean = false,
        providers: List<WearLyricProvider> = listOf(WearLyricProvider.NETEASE, WearLyricProvider.QQ),
    ): Pair<LyricInfo, WearLyricProvider>? = withContext(Dispatchers.IO) {
        val durationMs = parseIntervalToMs(song.interval)
        val parsed = WearLyricSongMatcher.parseQuery(song.name, song.singer, durationMs)
        if (parsed.primaryKeyword.isBlank()) return@withContext null

        val candidates = searchCandidates(
            keyword = parsed.primaryKeyword,
            referenceTitle = song.name,
            referenceArtist = song.singer,
            durationMs = durationMs,
            providers = providers,
            limitPerSource = 4,
        ).filter { it.score >= AUTO_MATCH_THRESHOLD }

        var fallback: Pair<LyricInfo, WearLyricProvider>? = null
        for (cand in candidates.take(4)) {
            val info = fetchLyricInfo(cand) ?: continue
            if (!info.tlyric.isNullOrBlank()) {
                return@withContext info to cand.provider
            }
            if (!requireTranslation && fallback == null) {
                fallback = info to cand.provider
            }
        }
        fallback
    }

    // ---- Netease ----
    private suspend fun searchNetease(keyword: String, limit: Int): List<WearLyricCandidate> {
        val resp = httpClient.post("https://music.163.com/api/cloudsearch/pc") {
            header("Referer", "https://music.163.com/")
            header("User-Agent", NETEASE_UA)
            setBody(
                FormDataContent(
                    Parameters.build {
                        append("s", keyword)
                        append("type", "1")
                        append("limit", limit.toString())
                        append("offset", "0")
                    },
                ),
            )
        }
        if (resp.status != HttpStatusCode.OK) return emptyList()
        val body = resp.bodyAsText()
        return parseNeteaseSearchJson(body)
    }

    private suspend fun fetchNeteaseLyric(candidate: WearLyricCandidate): LyricInfo? {
        val rawId = candidate.rawId.removePrefix("ne:")
        if (!NUMERIC_ID_RE.matches(rawId)) return null
        val resp = httpClient.post("https://music.163.com/api/song/lyric/v1") {
            header("Referer", "https://music.163.com/")
            header("User-Agent", NETEASE_UA)
            setBody(
                FormDataContent(
                    Parameters.build {
                        append("id", rawId)
                        append("lv", "-1")
                        append("tv", "-1")
                        append("rv", "-1")
                        append("yv", "-1")
                        append("ytv", "-1")
                        append("yrv", "-1")
                        append("cp", "false")
                    },
                ),
            )
        }
        if (resp.status != HttpStatusCode.OK) return null
        return WearLyricProcessor.parseNeteaseLyricJson(resp.bodyAsText())
    }

    // ---- QQ Music ----
    private suspend fun searchQq(keyword: String, limit: Int): List<WearLyricCandidate> {
        val url = "https://c.y.qq.com/soso/fcgi-bin/search_for_qq_cp?format=json&aggr=1&w=${urlEncode(keyword)}&n=$limit&p=1"
        val resp = httpClient.get(url) {
            header("User-Agent", "Mozilla/5.0")
            header("Referer", "https://y.qq.com/")
        }
        if (resp.status != HttpStatusCode.OK) return emptyList()
        return parseQqSearchJson(resp.bodyAsText())
    }

    private suspend fun fetchQqLyric(candidate: WearLyricCandidate): LyricInfo? {
        val songMid = candidate.rawId.removePrefix("qq:")
        if (!QQ_MID_RE.matches(songMid)) return null
        val url = "https://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg?songmid=${urlEncode(songMid)}&format=json&nobase64=1&g_tk=5381"
        val resp = httpClient.get(url) {
            header("User-Agent", "Mozilla/5.0")
            header("Referer", "https://y.qq.com/")
        }
        if (resp.status != HttpStatusCode.OK) return null
        return WearLyricProcessor.parseQqLyricJson(resp.bodyAsText())
    }

    // ---- Kugou (KRC word-by-word + translation + romaji) ----
    private fun signKugouParams(custom: Map<String, String>, isLyric: Boolean): Map<String, String> {
        val params = TreeMap<String, String>()
        if (isLyric) {
            params["appid"] = "3116"
            params["clientver"] = "11070"
        } else {
            params["userid"] = "0"
            params["appid"] = "3116"
            params["token"] = ""
            params["clienttime"] = (System.currentTimeMillis() / 1000L).toString()
            params["iscorrection"] = "1"
            params["uuid"] = "-"
            params["mid"] = kugouMid
            params["dfid"] = "-"
            params["clientver"] = "11070"
            params["platform"] = "AndroidFilter"
        }
        params.putAll(custom)
        val sorted = params.entries.joinToString("") { (k, v) -> "$k=$v" }
        params["signature"] = WearLyricProcessor.md5Hex(KUGOU_SALT + sorted + KUGOU_SALT)
        return params
    }

    private fun buildQuery(params: Map<String, String>): String =
        params.entries.sortedBy { it.key }.joinToString("&") { (k, v) -> "${urlEncode(k)}=${urlEncode(v)}" }

    private suspend fun searchKugou(keyword: String, limit: Int): List<WearLyricCandidate> {
        val params = signKugouParams(
            mapOf("keyword" to keyword, "page" to "1", "pagesize" to limit.toString()),
            isLyric = false,
        )
        val resp = httpClient.get("https://complexsearch.kugou.com/v2/search/song?" + buildQuery(params)) {
            header("User-Agent", KUGOU_UA)
        }
        if (resp.status != HttpStatusCode.OK) return emptyList()
        return parseKugouSearchJson(resp.bodyAsText())
    }

    private suspend fun fetchKugouLyric(candidate: WearLyricCandidate): LyricInfo? {
        val hash = (candidate.meta["hash"] ?: candidate.rawId).removePrefix("kg:")
        if (!KUGOU_HASH_RE.matches(hash)) return null
        val searchParams = signKugouParams(
            mapOf(
                "album_audio_id" to (candidate.meta["albumAudioId"] ?: ""),
                "duration" to candidate.durationMs.toString(),
                "hash" to hash,
                "keyword" to listOf(candidate.artist, candidate.title).filter { it.isNotBlank() }.joinToString(" - "),
                "lrctxt" to "1",
                "man" to "no",
            ),
            isLyric = true,
        )
        val searchResp = httpClient.get("https://lyrics.kugou.com/v1/search?" + buildQuery(searchParams)) {
            header("User-Agent", KUGOU_UA)
        }
        if (searchResp.status != HttpStatusCode.OK) return null
        val candRoot = WearLyricProcessor.parseJsonObject(searchResp.bodyAsText()) ?: return null
        val first = with(WearLyricProcessor) {
            candRoot["candidates"]?.asArrayOrNull()?.firstOrNull()?.asObjectOrNull()
        } ?: return null
        val candId = with(WearLyricProcessor) { first["id"]?.asStringOrNull()?.trim().orEmpty() }
        val accessKey = with(WearLyricProcessor) { first["accesskey"]?.asStringOrNull()?.trim().orEmpty() }
        if (candId.isEmpty() || accessKey.isEmpty()) return null

        // Try KRC first for word-by-word + translation + romaji
        val krcParams = signKugouParams(
            mapOf(
                "accesskey" to accessKey,
                "charset" to "utf8",
                "client" to "mobi",
                "fmt" to "krc",
                "id" to candId,
                "ver" to "1",
            ),
            isLyric = true,
        )
        val krcResp = httpClient.get("https://lyrics.kugou.com/download?" + buildQuery(krcParams)) {
            header("User-Agent", KUGOU_UA)
        }
        if (krcResp.status == HttpStatusCode.OK) {
            val krcContent = with(WearLyricProcessor) {
                parseJsonObject(krcResp.bodyAsText())?.get("content")?.asStringOrNull()
            }
            val decodedKrc = WearLyricProcessor.decodeKugouKrc(krcContent)
            WearLyricProcessor.convertKrcToLyricInfo(decodedKrc)?.let { return it }
        }

        // Fallback to plain LRC
        val lrcParams = signKugouParams(
            mapOf(
                "accesskey" to accessKey,
                "charset" to "utf8",
                "client" to "mobi",
                "fmt" to "lrc",
                "id" to candId,
                "ver" to "1",
            ),
            isLyric = true,
        )
        val lrcResp = httpClient.get("https://lyrics.kugou.com/download?" + buildQuery(lrcParams)) {
            header("User-Agent", KUGOU_UA)
        }
        if (lrcResp.status != HttpStatusCode.OK) return null
        val lrcContent = with(WearLyricProcessor) {
            parseJsonObject(lrcResp.bodyAsText())?.get("content")?.asStringOrNull()
        }
        val clean = WearLyricProcessor.cleanLrcText(WearLyricProcessor.base64DecodeUtf8(lrcContent))
        return if (clean.isNotBlank()) LyricInfo(lyric = clean) else null
    }

    // ---- Kuwo ----
    private suspend fun searchKuwo(keyword: String, limit: Int): List<WearLyricCandidate> {
        val qs = listOf(
            "all=${urlEncode(keyword)}",
            "ft=music",
            "rformat=json",
            "encoding=utf8",
            "rn=$limit",
            "pn=0",
            "vipver=1",
        ).joinToString("&")
        val resp = httpClient.get("https://search.kuwo.cn/r.s?$qs") {
            header("User-Agent", KUWO_UA)
            header("Referer", "https://www.kuwo.cn/")
        }
        if (resp.status != HttpStatusCode.OK) return emptyList()
        return parseKuwoAbslist(resp.bodyAsText())
    }

    private suspend fun fetchKuwoLyric(candidate: WearLyricCandidate): LyricInfo? {
        val rid = candidate.rawId.removePrefix("kw:")
        if (!NUMERIC_ID_RE.matches(rid)) return null
        val resp = httpClient.get("https://kuwo.cn/openapi/v1/www/lyric/getlyric?musicId=${urlEncode(rid)}&httpsStatus=1") {
            header("User-Agent", KUWO_UA)
            header("Referer", "https://www.kuwo.cn/")
        }
        if (resp.status != HttpStatusCode.OK) return null
        return WearLyricProcessor.parseKuwoLyricJson(resp.bodyAsText())
    }

    // ---- LRCLIB ----
    private suspend fun searchLrclib(keyword: String, limit: Int): List<WearLyricCandidate> {
        val resp = httpClient.get("https://lrclib.net/api/search?q=${urlEncode(keyword)}") {
            header("Accept", "application/json")
            header("User-Agent", "LX-Music-Wear/2.0.11")
        }
        if (resp.status != HttpStatusCode.OK) return emptyList()
        return parseLrclibSearchJson(resp.bodyAsText(), limit)
    }

    private suspend fun fetchLrclibLyric(candidate: WearLyricCandidate): LyricInfo? {
        val inline = candidate.meta["inlineLrc"]
        if (!inline.isNullOrBlank()) {
            val clean = WearLyricProcessor.cleanLrcText(inline)
            return if (clean.isNotBlank()) LyricInfo(lyric = clean) else null
        }
        val rawId = candidate.rawId.removePrefix("lrc:")
        if (!NUMERIC_ID_RE.matches(rawId)) return null
        val resp = httpClient.get("https://lrclib.net/api/get/${urlEncode(rawId)}") {
            header("Accept", "application/json")
            header("User-Agent", "LX-Music-Wear/2.0.11")
        }
        if (resp.status != HttpStatusCode.OK) return null
        return with(WearLyricProcessor) {
            val root = parseJsonObject(resp.bodyAsText()) ?: return@with null
            if (root["instrumental"]?.asBooleanOrNull() == true) return@with null
            val synced = root["syncedLyrics"]?.asStringOrNull().orEmpty()
            val plain = root["plainLyrics"]?.asStringOrNull().orEmpty()
            val clean = cleanLrcText(synced.ifBlank { plain })
            if (clean.isNotBlank()) LyricInfo(lyric = clean) else null
        }
    }

    companion object {
        private const val SOURCE_TIMEOUT_MS = 4_800L
        private const val LYRIC_FETCH_TIMEOUT_MS = 5_500L
        private const val AUTO_MATCH_THRESHOLD = 75
        private const val NETEASE_UA = "Mozilla/5.0 (Windows NT 10.0; WOW64) AppleWebKit/537.36 Chrome/91.0.4472.164 Safari/537.36"
        private const val KUGOU_SALT = "LnT6xpN3khm36zse0QzvmgTZ3waWdRSA"
        private const val KUGOU_UA = "Android14-1070-11070-201-0-SearchSong-wifi"
        private const val KUWO_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/120.0.0.0 Safari/537.36"
        private val NUMERIC_ID_RE = Regex("^[1-9][0-9]{0,14}$")
        private val QQ_MID_RE = Regex("^[A-Za-z0-9]{4,40}$")
        private val KUGOU_HASH_RE = Regex("^[A-Fa-f0-9]{16,64}$")

        private fun urlEncode(value: String): String = URLEncoder.encode(value, "UTF-8")

        internal fun parseIntervalToMs(interval: String?): Long {
            if (interval.isNullOrBlank()) return 0L
            val parts = interval.trim().split(":")
            return when (parts.size) {
                2 -> {
                    val m = parts[0].toLongOrNull() ?: return 0L
                    val s = parts[1].toLongOrNull() ?: return 0L
                    (m * 60L + s) * 1000L
                }
                3 -> {
                    val h = parts[0].toLongOrNull() ?: return 0L
                    val m = parts[1].toLongOrNull() ?: return 0L
                    val s = parts[2].toLongOrNull() ?: return 0L
                    (h * 3600L + m * 60L + s) * 1000L
                }
                else -> 0L
            }
        }

        internal fun parseNeteaseSearchJson(body: String): List<WearLyricCandidate> = with(WearLyricProcessor) {
            val root = parseJsonObject(body) ?: return emptyList()
            if (root["code"]?.asIntOrNull() != 200) return emptyList()
            val songs = root["result"]?.asObjectOrNull()?.get("songs")?.asArrayOrNull() ?: return emptyList()
            songs.mapNotNull { elem ->
                val song = elem.asObjectOrNull() ?: return@mapNotNull null
                val rawId = song["id"]?.asStringOrNull()?.trim().orEmpty()
                if (!NUMERIC_ID_RE.matches(rawId)) return@mapNotNull null
                val artistsArr = song["ar"]?.asArrayOrNull() ?: song["artists"]?.asArrayOrNull()
                val artists = artistsArr?.mapNotNull { it.asObjectOrNull()?.get("name")?.asStringOrNull()?.trim() }
                    ?.filter { it.isNotEmpty() }.orEmpty()
                val albumName = (song["al"]?.asObjectOrNull() ?: song["album"]?.asObjectOrNull())
                    ?.get("name")?.asStringOrNull().orEmpty()
                val dur = song["dt"]?.asLongOrNull()?.takeIf { it > 0L } ?: song["duration"]?.asLongOrNull() ?: 0L
                WearLyricCandidate(
                    id = "ne:$rawId",
                    rawId = rawId,
                    provider = WearLyricProvider.NETEASE,
                    title = song["name"]?.asStringOrNull().orEmpty().ifBlank { "未知曲目" }.take(80),
                    artist = artists.joinToString(" / ").take(160),
                    album = albumName.take(80),
                    durationMs = dur,
                )
            }
        }

        internal fun parseQqSearchJson(body: String): List<WearLyricCandidate> = with(WearLyricProcessor) {
            val root = parseJsonObject(body) ?: return emptyList()
            val list = root["data"]?.asObjectOrNull()?.get("song")?.asObjectOrNull()?.get("list")?.asArrayOrNull()
                ?: return emptyList()
            list.mapNotNull { elem ->
                val item = elem.asObjectOrNull() ?: return@mapNotNull null
                val mid = item["songmid"]?.asStringOrNull()?.ifEmpty { null }
                    ?: item["mid"]?.asStringOrNull().orEmpty()
                if (!QQ_MID_RE.matches(mid.trim())) return@mapNotNull null
                val singers = item["singer"]?.asArrayOrNull()
                    ?.mapNotNull { it.asObjectOrNull()?.get("name")?.asStringOrNull()?.trim() }
                    ?.filter { it.isNotEmpty() }.orEmpty()
                val title = item["songname"]?.asStringOrNull()
                    ?: item["title"]?.asStringOrNull()
                    ?: item["name"]?.asStringOrNull() ?: "未知曲目"
                val album = item["albumname"]?.asStringOrNull()
                    ?: item["album"]?.asObjectOrNull()?.get("name")?.asStringOrNull().orEmpty()
                WearLyricCandidate(
                    id = "qq:$mid",
                    rawId = mid,
                    provider = WearLyricProvider.QQ,
                    title = decodeHtmlEntities(title).take(80),
                    artist = decodeHtmlEntities(singers.joinToString(" / ")).take(160),
                    album = decodeHtmlEntities(album).take(80),
                    durationMs = (item["interval"]?.asLongOrNull() ?: 0L) * 1000L,
                )
            }
        }

        internal fun parseKugouSearchJson(body: String): List<WearLyricCandidate> = with(WearLyricProcessor) {
            val root = parseJsonObject(body) ?: return emptyList()
            if ((root["error_code"]?.asIntOrNull() ?: 0) != 0) return emptyList()
            val list = root["data"]?.asObjectOrNull()?.get("lists")?.asArrayOrNull() ?: return emptyList()
            list.mapNotNull { elem ->
                val item = elem.asObjectOrNull() ?: return@mapNotNull null
                val hash = item["FileHash"]?.asStringOrNull()?.trim().orEmpty()
                if (!KUGOU_HASH_RE.matches(hash)) return@mapNotNull null
                val singersArr = item["Singers"]?.asArrayOrNull()
                val singers = if (!singersArr.isNullOrEmpty()) {
                    singersArr.mapNotNull {
                        val obj = it.asObjectOrNull()
                        (obj?.get("name")?.asStringOrNull() ?: obj?.get("Name")?.asStringOrNull())?.trim()
                    }.filter { it.isNotEmpty() }
                } else {
                    item["SingerName"]?.asStringOrNull().orEmpty()
                        .split("、").map { it.trim() }.filter { it.isNotEmpty() }
                }
                WearLyricCandidate(
                    id = "kg:$hash",
                    rawId = hash,
                    provider = WearLyricProvider.KUGOU,
                    title = item["SongName"]?.asStringOrNull().orEmpty().ifBlank { "未知曲目" }.take(80),
                    artist = singers.joinToString(" / ").take(160),
                    album = item["AlbumName"]?.asStringOrNull().orEmpty().take(80),
                    durationMs = (item["Duration"]?.asLongOrNull() ?: 0L) * 1000L,
                    meta = mapOf(
                        "hash" to hash,
                        "albumAudioId" to item["ID"]?.asStringOrNull().orEmpty(),
                    ),
                )
            }
        }

        internal fun parseKuwoAbslist(rawBody: String): List<WearLyricCandidate> {
            val listIdx = rawBody.indexOf("abslist")
            if (listIdx < 0) return emptyList()
            val arrStart = rawBody.indexOf('[', listIdx)
            if (arrStart < 0) return emptyList()

            val items = mutableListOf<String>()
            var depth = 0
            var inQuote = '\u0000'
            var escaped = false
            var objStart = -1

            for (i in (arrStart + 1) until rawBody.length) {
                val ch = rawBody[i]
                if (inQuote != '\u0000') {
                    if (escaped) escaped = false
                    else if (ch == '\\') escaped = true
                    else if (ch == inQuote) inQuote = '\u0000'
                    continue
                }
                if (ch == '\'' || ch == '"') {
                    inQuote = ch
                    continue
                }
                when (ch) {
                    '{' -> {
                        if (depth == 0) objStart = i
                        depth++
                    }
                    '}' -> {
                        depth--
                        if (depth == 0 && objStart >= 0) {
                            items.add(rawBody.substring(objStart, i + 1))
                            objStart = -1
                        }
                    }
                    ']' -> if (depth == 0) break
                }
            }

            fun extractField(objStr: String, field: String): String {
                val re = Regex("""['"]$field['"]\s*:\s*(['"])((?:\\.|(?!\1).)*)\1""")
                val m = re.find(objStr) ?: return ""
                val raw = m.groupValues[2]
                    .replace("\\'", "'")
                    .replace("\\\"", "\"")
                    .replace("\\\\", "\\")
                return WearLyricProcessor.decodeHtmlEntities(raw)
            }

            return items.mapNotNull { chunk ->
                val rid = extractField(chunk, "MUSICRID").removePrefix("MUSIC_").trim()
                if (!NUMERIC_ID_RE.matches(rid)) return@mapNotNull null
                val title = extractField(chunk, "SONGNAME").ifEmpty { extractField(chunk, "NAME") }
                if (title.isEmpty()) return@mapNotNull null
                val artist = extractField(chunk, "ARTIST").replace("&", " / ")
                val album = extractField(chunk, "ALBUM")
                val durSec = extractField(chunk, "DURATION").toDoubleOrNull() ?: 0.0
                WearLyricCandidate(
                    id = "kw:$rid",
                    rawId = rid,
                    provider = WearLyricProvider.KUWO,
                    title = title.take(80),
                    artist = artist.take(160),
                    album = album.take(80),
                    durationMs = if (durSec > 0.0) (durSec * 1000.0).roundToLong() else 0L,
                )
            }
        }

        internal fun parseLrclibSearchJson(body: String, limit: Int): List<WearLyricCandidate> = with(WearLyricProcessor) {
            val items = parseJsonArray(body) ?: return emptyList()
            val out = mutableListOf<WearLyricCandidate>()
            for (i in 0 until min(items.size, limit)) {
                val item = items[i].asObjectOrNull() ?: continue
                val rawId = item["id"]?.asStringOrNull()?.trim().orEmpty()
                if (!NUMERIC_ID_RE.matches(rawId)) continue
                if (item["instrumental"]?.asBooleanOrNull() == true) continue
                val synced = item["syncedLyrics"]?.asStringOrNull().orEmpty()
                val plain = item["plainLyrics"]?.asStringOrNull().orEmpty()
                val inlineLrc = synced.ifBlank { plain }
                val durSec = item["duration"]?.asDoubleOrNull() ?: 0.0
                out.add(
                    WearLyricCandidate(
                        id = "lrc:$rawId",
                        rawId = rawId,
                        provider = WearLyricProvider.LRCLIB,
                        title = (item["trackName"]?.asStringOrNull() ?: item["name"]?.asStringOrNull() ?: "未知曲目").take(80),
                        artist = item["artistName"]?.asStringOrNull().orEmpty().take(160),
                        album = item["albumName"]?.asStringOrNull().orEmpty().take(80),
                        durationMs = if (durSec > 0.0) (durSec * 1000.0).roundToLong() else 0L,
                        meta = if (inlineLrc.isNotBlank()) mapOf("inlineLrc" to inlineLrc) else emptyMap(),
                    ),
                )
            }
            out
        }
    }
}
