package cn.guoyujie666.music.compose.core.lyric

import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.roundToLong

/**
 * Parser for TTML (Timed Text Markup Language) lyrics including:
 * - Standard W3C TTML (`<tt>`, `<body>`, `<div>`, `<p>`, `<span>`)
 * - Apple Music / AMLL extensions (`itunes:timing="Word"`, `ttm:agent`,
 *   `ttm:role="x-bg"` background vocals, `ttm:role="x-translation"`, `ttm:role="x-roman"`,
 *   and `<head><metadata><iTunesMetadata><translations>/<transliterations>`)
 * - Multiple timestamp syntaxes (`hh:mm:ss.fff`, `mm:ss.ff`, `ss.fff`, `12.5s`, `12500ms`, `1000t`)
 *
 * Uses JDK/Android standard DOM (`DocumentBuilderFactory`) so it works identically on Android
 * devices and plain JVM unit tests while preserving inter-span whitespace text nodes.
 */
object TtmlLyricParser {

    private val XML_TAG_START = Regex("""^\s*(?:<\?xml[^>]*>\s*)?<tt(?:\s|>|/)""", RegexOption.IGNORE_CASE)
    private val COLON_TIME_REGEX = Regex("""^(?:(\d+):)?(\d{1,2}):(\d{1,2})(?:\.(\d{1,6}))?$""")
    private val SEC_ONLY_TIME_REGEX = Regex("""^(\d+)(?:\.(\d{1,6}))?$""")
    private val METRIC_TIME_REGEX = Regex("""^(\d+(?:\.\d+)?)(h|m|s|ms|f|t)$""", RegexOption.IGNORE_CASE)

    fun isTtml(raw: String): Boolean {
        val trimmed = raw.trimStart('\uFEFF', ' ', '\t', '\r', '\n')
        if (!trimmed.startsWith('<')) return false
        return XML_TAG_START.containsMatchIn(trimmed) ||
            trimmed.contains("http://www.w3.org/ns/ttml", ignoreCase = true) ||
            (trimmed.contains("<tt", ignoreCase = true) && trimmed.contains("<body", ignoreCase = true))
    }

    fun parse(raw: String): ParsedLyric {
        val cleaned = raw.trimStart('\uFEFF').trim()
        if (cleaned.isEmpty()) return ParsedLyric()
        return runCatching { parseDom(cleaned) }.getOrElse { ParsedLyric() }
    }

    private data class AgentInfo(val id: String, val type: String, val name: String?)

    private fun parseDom(xml: String): ParsedLyric {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            isExpandEntityReferences = false
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        }
        val doc = factory.newDocumentBuilder().parse(InputSource(StringReader(xml)))
        val root = doc.documentElement ?: return ParsedLyric()

        val tickRate = attr(root, "tickRate")?.toLongOrNull()?.takeIf { it > 0 } ?: 1_000L
        val frameRate = attr(root, "frameRate")?.toDoubleOrNull()?.takeIf { it > 0.0 } ?: 30.0

        var title: String? = null
        var artist: String? = null
        val agents = LinkedHashMap<String, AgentInfo>()
        val translationsByKey = mutableMapOf<String, String>()
        val romajiByKey = mutableMapOf<String, String>()

        val head = findFirstDescendant(root, "head")
        if (head != null) {
            findAllDescendants(head, "title").firstOrNull()?.textContent?.trim()?.takeIf { it.isNotEmpty() }?.let {
                title = it
            }
            for (agentEl in findAllDescendants(head, "agent")) {
                val id = attr(agentEl, "id") ?: continue
                val type = (attr(agentEl, "type") ?: "person").lowercase()
                val name = findFirstDescendant(agentEl, "name")?.textContent?.trim()?.takeIf { it.isNotEmpty() }
                agents[id] = AgentInfo(id, type, name)
                if (artist == null && name != null) artist = name
            }
            for (block in findAllDescendants(head, "translations")) {
                for (textEl in findAllDescendants(block, "text")) {
                    val key = attr(textEl, "for") ?: continue
                    val value = textEl.textContent?.trim().orEmpty()
                    if (value.isNotEmpty()) translationsByKey.putIfAbsent(key, value)
                }
            }
            for (block in findAllDescendants(head, "transliterations")) {
                for (textEl in findAllDescendants(block, "text")) {
                    val key = attr(textEl, "for") ?: continue
                    val value = textEl.textContent?.trim().orEmpty()
                    if (value.isNotEmpty()) romajiByKey.putIfAbsent(key, value)
                }
            }
        }

        val body = findFirstDescendant(root, "body") ?: return ParsedLyric(title = title, artist = artist)
        val lines = mutableListOf<LyricLine>()
        for (pEl in findAllDescendants(body, "p")) {
            emitParagraph(
                pEl = pEl,
                tickRate = tickRate,
                frameRate = frameRate,
                agents = agents,
                translationsByKey = translationsByKey,
                romajiByKey = romajiByKey,
                out = lines,
            )
        }

        val distinctRoles = lines.map { it.singerRole }.filter { it != SingerRole.Unknown }.toSet()
        val normalized = if (distinctRoles.size >= 2) {
            lines
        } else {
            lines.map { if (it.singerRole == SingerRole.Unknown) it else it.copy(singerRole = SingerRole.Unknown) }
        }

        return ParsedLyric(
            lines = normalized.sortedWith(compareBy<LyricLine> { it.timeMs }.thenBy { if (it.isBackgroundVocal) 1 else 0 }),
            title = title,
            artist = artist,
        )
    }

    private fun emitParagraph(
        pEl: Element,
        tickRate: Long,
        frameRate: Double,
        agents: Map<String, AgentInfo>,
        translationsByKey: Map<String, String>,
        romajiByKey: Map<String, String>,
        out: MutableList<LyricLine>,
    ) {
        val pBeginMs = parseTimeMs(attr(pEl, "begin"), tickRate, frameRate)
        val pEndMs = parseTimeMs(attr(pEl, "end"), tickRate, frameRate)
        val role = resolveSingerRole(attr(pEl, "agent"), agents)
        val pKey = attr(pEl, "key")

        val lineStartMs = pBeginMs ?: findEarliestSpanBegin(pEl, tickRate, frameRate) ?: return

        var inlineTranslation: String? = null
        var inlineRomaji: String? = null
        val bgElements = mutableListOf<Element>()
        val mainWords = mutableListOf<LyricWord>()
        val plainBuilder = StringBuilder()

        fun appendTrailingSpaceToLastWord() {
            if (mainWords.isNotEmpty()) {
                val last = mainWords.last()
                if (!last.text.endsWith(" ")) {
                    mainWords[mainWords.lastIndex] = last.copy(text = last.text + " ")
                }
            }
        }

        fun walkMain(node: Node) {
            val children = node.childNodes
            for (i in 0 until children.length) {
                val child = children.item(i)
                when (child.nodeType) {
                    Node.TEXT_NODE, Node.CDATA_SECTION_NODE -> {
                        val raw = child.nodeValue.orEmpty()
                        val normalized = normalizeSpaces(raw)
                        if (normalized.isNotEmpty()) {
                            if (normalized == " ") {
                                if (plainBuilder.isNotEmpty() && !plainBuilder.endsWith(' ')) {
                                    plainBuilder.append(' ')
                                }
                                appendTrailingSpaceToLastWord()
                            } else {
                                plainBuilder.append(normalized)
                            }
                        }
                    }
                    Node.ELEMENT_NODE -> {
                        val el = child as Element
                        val local = localNameOf(el.tagName)
                        if (local == "br") {
                            if (plainBuilder.isNotEmpty() && !plainBuilder.endsWith(' ')) plainBuilder.append(' ')
                            appendTrailingSpaceToLastWord()
                            continue
                        }
                        if (local != "span") {
                            walkMain(el)
                            continue
                        }
                        when (attr(el, "role")?.lowercase()) {
                            "x-translation" -> {
                                val t = normalizeSpaces(el.textContent.orEmpty()).trim()
                                if (t.isNotEmpty()) inlineTranslation = t
                            }
                            "x-roman", "x-romaji" -> {
                                val r = normalizeSpaces(el.textContent.orEmpty()).trim()
                                if (r.isNotEmpty()) inlineRomaji = r
                            }
                            "x-bg" -> bgElements.add(el)
                            else -> {
                                val spanBegin = parseTimeMs(attr(el, "begin"), tickRate, frameRate)
                                val spanEnd = parseTimeMs(attr(el, "end"), tickRate, frameRate)
                                val hasChildSpans = hasChildElement(el, "span")
                                if (!hasChildSpans && spanBegin != null) {
                                    val wordText = normalizeSpaces(el.textContent.orEmpty())
                                    if (wordText.isNotEmpty()) {
                                        plainBuilder.append(wordText)
                                        val relStart = (spanBegin - lineStartMs).coerceAtLeast(0L)
                                        val dur = ((spanEnd ?: pEndMs ?: (spanBegin + 250L)) - spanBegin).coerceAtLeast(30L)
                                        mainWords.add(LyricWord(text = wordText, startTime = relStart, duration = dur))
                                    }
                                } else {
                                    walkMain(el)
                                }
                            }
                        }
                    }
                }
            }
        }

        walkMain(pEl)

        val finalWords = mainWords.takeIf { it.isNotEmpty() }?.let { list ->
            val last = list.last()
            val trimmedLast = last.text.trimEnd()
            if (trimmedLast.isEmpty() && list.size > 1) list.dropLast(1)
            else list.dropLast(1) + last.copy(text = trimmedLast)
        }
        val finalText = if (finalWords != null) {
            finalWords.joinToString(separator = "") { it.text }.trim()
        } else {
            plainBuilder.toString().trim()
        }

        val translation = inlineTranslation ?: pKey?.let { translationsByKey[it] }
        val romaji = inlineRomaji ?: pKey?.let { romajiByKey[it] }

        if (finalText.isNotEmpty()) {
            out.add(
                LyricLine(
                    timeMs = lineStartMs,
                    text = finalText,
                    translation = translation,
                    romaji = romaji,
                    words = finalWords,
                    singerRole = role,
                    isBackgroundVocal = false,
                )
            )
        }

        for (bgEl in bgElements) {
            emitBackgroundVocal(bgEl, lineStartMs, pEndMs, role, tickRate, frameRate, out)
        }
    }

    private fun emitBackgroundVocal(
        bgEl: Element,
        parentStartMs: Long,
        parentEndMs: Long?,
        role: SingerRole,
        tickRate: Long,
        frameRate: Double,
        out: MutableList<LyricLine>,
    ) {
        val bgStart = parseTimeMs(attr(bgEl, "begin"), tickRate, frameRate)
            ?: findEarliestSpanBegin(bgEl, tickRate, frameRate)
            ?: parentStartMs
        val bgEnd = parseTimeMs(attr(bgEl, "end"), tickRate, frameRate) ?: parentEndMs
        var bgTrans: String? = null
        var bgRoma: String? = null
        val bgWords = mutableListOf<LyricWord>()
        val bgBuilder = StringBuilder()

        fun walkBg(node: Node) {
            val children = node.childNodes
            for (i in 0 until children.length) {
                val child = children.item(i)
                when (child.nodeType) {
                    Node.TEXT_NODE, Node.CDATA_SECTION_NODE -> {
                        val norm = normalizeSpaces(child.nodeValue.orEmpty())
                        if (norm.isNotEmpty()) {
                            if (norm == " ") {
                                if (bgBuilder.isNotEmpty() && !bgBuilder.endsWith(' ')) bgBuilder.append(' ')
                                if (bgWords.isNotEmpty() && !bgWords.last().text.endsWith(" ")) {
                                    val last = bgWords.last()
                                    bgWords[bgWords.lastIndex] = last.copy(text = last.text + " ")
                                }
                            } else {
                                bgBuilder.append(norm)
                            }
                        }
                    }
                    Node.ELEMENT_NODE -> {
                        val el = child as Element
                        when (attr(el, "role")?.lowercase()) {
                            "x-translation" -> bgTrans = normalizeSpaces(el.textContent.orEmpty()).trim().takeIf { it.isNotEmpty() }
                            "x-roman", "x-romaji" -> bgRoma = normalizeSpaces(el.textContent.orEmpty()).trim().takeIf { it.isNotEmpty() }
                            else -> {
                                val begin = parseTimeMs(attr(el, "begin"), tickRate, frameRate)
                                val end = parseTimeMs(attr(el, "end"), tickRate, frameRate)
                                if (!hasChildElement(el, "span") && begin != null) {
                                    val txt = normalizeSpaces(el.textContent.orEmpty())
                                    if (txt.isNotEmpty()) {
                                        bgBuilder.append(txt)
                                        val rel = (begin - bgStart).coerceAtLeast(0L)
                                        val dur = ((end ?: bgEnd ?: (begin + 250L)) - begin).coerceAtLeast(30L)
                                        bgWords.add(LyricWord(text = txt, startTime = rel, duration = dur))
                                    }
                                } else {
                                    walkBg(el)
                                }
                            }
                        }
                    }
                }
            }
        }

        walkBg(bgEl)
        val text = bgBuilder.toString().trim()
        if (text.isNotEmpty()) {
            out.add(
                LyricLine(
                    timeMs = bgStart,
                    text = text,
                    translation = bgTrans,
                    romaji = bgRoma,
                    words = bgWords.takeIf { it.isNotEmpty() },
                    singerRole = role,
                    isBackgroundVocal = true,
                )
            )
        }
    }

    private fun findEarliestSpanBegin(root: Element, tickRate: Long, frameRate: Double): Long? {
        var min: Long? = null
        for (span in findAllDescendants(root, "span")) {
            if (attr(span, "role")?.lowercase() in setOf("x-translation", "x-roman", "x-romaji")) continue
            val t = parseTimeMs(attr(span, "begin"), tickRate, frameRate)
            if (t != null && (min == null || t < min)) min = t
        }
        return min
    }

    private fun resolveSingerRole(agentId: String?, agents: Map<String, AgentInfo>): SingerRole {
        if (agentId.isNullOrBlank()) return SingerRole.Unknown
        val info = agents[agentId]
        if (info?.type == "group" || agentId.equals("v1000", ignoreCase = true) || agentId.equals("all", ignoreCase = true)) {
            return SingerRole.Chorus
        }
        val personIds = agents.values.filter { it.type != "group" }.map { it.id }
        val idx = personIds.indexOf(agentId)
        return when {
            idx == 0 -> SingerRole.Male
            idx == 1 -> SingerRole.Female
            idx > 1 -> SingerRole.Chorus
            agentId.endsWith("1") -> SingerRole.Male
            agentId.endsWith("2") -> SingerRole.Female
            else -> SingerRole.Unknown
        }
    }

    internal fun parseTimeMs(raw: String?, tickRate: Long = 1_000L, frameRate: Double = 30.0): Long? {
        val text = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        COLON_TIME_REGEX.matchEntire(text)?.let { m ->
            val hours = m.groupValues[1].toLongOrNull() ?: 0L
            val minutes = m.groupValues[2].toLong()
            val seconds = m.groupValues[3].toLong()
            val millis = parseFractionMillis(m.groupValues[4])
            return ((hours * 3600L + minutes * 60L + seconds) * 1000L) + millis
        }
        METRIC_TIME_REGEX.matchEntire(text)?.let { m ->
            val value = m.groupValues[1].toDoubleOrNull() ?: return null
            return when (m.groupValues[2].lowercase()) {
                "h" -> (value * 3_600_000.0).roundToLong()
                "m" -> (value * 60_000.0).roundToLong()
                "s" -> (value * 1_000.0).roundToLong()
                "ms" -> value.roundToLong()
                "f" -> (value * 1_000.0 / frameRate).roundToLong()
                "t" -> (value * 1_000.0 / tickRate.toDouble()).roundToLong()
                else -> null
            }
        }
        SEC_ONLY_TIME_REGEX.matchEntire(text)?.let { m ->
            val seconds = m.groupValues[1].toLong()
            val millis = parseFractionMillis(m.groupValues[2])
            return seconds * 1000L + millis
        }
        return null
    }

    private fun parseFractionMillis(frac: String): Long {
        if (frac.isEmpty()) return 0L
        return when (frac.length) {
            1 -> frac.toLong() * 100L
            2 -> frac.toLong() * 10L
            3 -> frac.toLong()
            else -> frac.substring(0, 3).toLong()
        }
    }

    private fun localNameOf(name: String?): String =
        name?.substringAfter(':')?.lowercase().orEmpty()

    private fun attr(el: Element, localName: String): String? {
        val attrs = el.attributes ?: return null
        val target = localName.lowercase()
        for (i in 0 until attrs.length) {
            val node = attrs.item(i)
            if (localNameOf(node.nodeName) == target) return node.nodeValue
        }
        return null
    }

    private fun findFirstDescendant(root: Element, localName: String): Element? {
        val target = localName.lowercase()
        val stack = ArrayDeque<Node>()
        stack.addLast(root)
        while (stack.isNotEmpty()) {
            val current = stack.removeFirst()
            val children = current.childNodes
            for (i in 0 until children.length) {
                val child = children.item(i)
                if (child.nodeType == Node.ELEMENT_NODE) {
                    val el = child as Element
                    if (localNameOf(el.tagName) == target) return el
                    stack.addLast(el)
                }
            }
        }
        return null
    }

    private fun findAllDescendants(root: Element, localName: String): List<Element> {
        val target = localName.lowercase()
        val result = mutableListOf<Element>()
        fun dfs(node: Node) {
            val children = node.childNodes
            for (i in 0 until children.length) {
                val child = children.item(i)
                if (child.nodeType == Node.ELEMENT_NODE) {
                    val el = child as Element
                    if (localNameOf(el.tagName) == target) result.add(el)
                    dfs(el)
                }
            }
        }
        dfs(root)
        return result
    }

    private fun hasChildElement(el: Element, localName: String): Boolean {
        val target = localName.lowercase()
        val children = el.childNodes
        for (i in 0 until children.length) {
            val child = children.item(i)
            if (child.nodeType == Node.ELEMENT_NODE && localNameOf((child as Element).tagName) == target) {
                return true
            }
        }
        return false
    }

    private fun normalizeSpaces(text: String): String =
        text.replace('\r', ' ').replace('\n', ' ').replace(Regex("""\s{2,}"""), " ")
}
