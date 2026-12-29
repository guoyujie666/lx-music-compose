package cn.guoyujie666.music.compose.core.lyric

import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import java.io.StringReader
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.roundToLong

/**
 * Parser for TTML (Timed Text Markup Language) lyrics including:
 * - Standard W3C TTML (`<tt>`, `<body>`, `<div>`, `<p>`, `<span>`, `par`/`seq` time containers,
 *   relative container timing, `dur` attributes, and mixed text + timed `<span>` content)
 * - Apple Music / AMLL extensions (`itunes:timing="Word"`, `ttm:agent`,
 *   `ttm:role="x-bg"` background vocals, `ttm:role="x-translation"`, `ttm:role="x-roman"`,
 *   and `<head><metadata><iTunesMetadata><translations>/<transliterations>`)
 * - Multiple timestamp syntaxes (`hh:mm:ss.fff`, `mm:ss.ff`, `ss.fff`, `12.5s`, `12500ms`, `1000t`)
 *
 * Uses JDK/Android standard DOM (`DocumentBuilderFactory`) fronted by a platform-independent
 * pre-parse security scanner (length, nesting depth, element count, DOCTYPE/ENTITY rejection)
 * so Android's Expat/Harmony parser and JVM Xerces enforce identical safety guarantees.
 */
object TtmlLyricParser {

    internal const val MAX_TTML_LENGTH = 512 * 1024
    internal const val MAX_XML_DEPTH = 64
    internal const val MAX_XML_ELEMENTS = 10_000
    internal const val MAX_TIME_MS = 86_400_000L * 7

    private val XML_TAG_START = Regex("""^\s*(?:<\?xml[^>]*>\s*)?<tt(?:\s|>|/)""", RegexOption.IGNORE_CASE)
    private val COLON_TIME_REGEX = Regex("""^(?:(\d+):)?(\d{1,2}):(\d{1,2})(?:\.(\d{1,6}))?$""")
    private val SEC_ONLY_TIME_REGEX = Regex("""^(\d+)(?:\.(\d{1,6}))?$""")
    private val METRIC_TIME_REGEX = Regex("""^(\d+(?:\.\d+)?)(h|m|s|ms|f|t)$""", RegexOption.IGNORE_CASE)
    private val MULTI_SPACE_REGEX = Regex("""\s{2,}""")

    fun isTtml(raw: String): Boolean {
        if (raw.length > MAX_TTML_LENGTH) return false
        val trimmed = raw.trimStart('\uFEFF', ' ', '\t', '\r', '\n')
        if (!trimmed.startsWith('<')) return false
        return XML_TAG_START.containsMatchIn(trimmed) ||
            trimmed.contains("http://www.w3.org/ns/ttml", ignoreCase = true) ||
            (trimmed.contains("<tt", ignoreCase = true) && trimmed.contains("<body", ignoreCase = true))
    }

    fun parse(raw: String): ParsedLyric {
        val cleaned = raw.trimStart('\uFEFF').trim()
        if (cleaned.isEmpty() || !validateXmlSafety(cleaned)) return ParsedLyric()
        return runCatching { parseDom(cleaned) }.getOrElse { ParsedLyric() }
    }

    /**
     * Platform-independent pre-parse XML guard.
     * Android's DocumentBuilderFactory may silently ignore Apache Xerces security features,
     * so we enforce length, DOCTYPE/ENTITY rejection, nesting depth, and element count here.
     */
    internal fun validateXmlSafety(xml: String): Boolean {
        if (xml.length > MAX_TTML_LENGTH) return false
        val n = xml.length
        var i = 0
        var depth = 0
        var elements = 0

        while (i < n) {
            val lt = xml.indexOf('<', i)
            if (lt < 0) break
            if (lt + 1 >= n) return false

            when {
                xml.startsWith("<!--", lt) -> {
                    val end = xml.indexOf("-->", lt + 4)
                    if (end < 0) return false
                    i = end + 3
                }
                xml.startsWith("<![CDATA[", lt) -> {
                    val end = xml.indexOf("]]>", lt + 9)
                    if (end < 0) return false
                    i = end + 3
                }
                xml.startsWith("<?", lt) -> {
                    val end = xml.indexOf("?>", lt + 2)
                    if (end < 0) return false
                    i = end + 2
                }
                xml[lt + 1] == '!' -> {
                    // Reject <!DOCTYPE, <!ENTITY, <!ELEMENT, <!ATTLIST, etc.
                    if (xml.regionMatches(lt, "<!DOCTYPE", 0, 9, ignoreCase = true) ||
                        xml.regionMatches(lt, "<!ENTITY", 0, 8, ignoreCase = true)
                    ) {
                        return false
                    }
                    val end = findTagEnd(xml, lt + 2)
                    if (end < 0) return false
                    i = end + 1
                }
                xml[lt + 1] == '/' -> {
                    val end = findTagEnd(xml, lt + 2)
                    if (end < 0) return false
                    depth = (depth - 1).coerceAtLeast(0)
                    i = end + 1
                }
                else -> {
                    val end = findTagEnd(xml, lt + 1)
                    if (end < 0) return false
                    elements++
                    if (elements > MAX_XML_ELEMENTS) return false
                    val selfClosing = end > lt + 1 && xml[end - 1] == '/'
                    if (!selfClosing) {
                        depth++
                        if (depth > MAX_XML_DEPTH) return false
                    }
                    i = end + 1
                }
            }
        }
        return true
    }

    private fun findTagEnd(xml: String, startIndex: Int): Int {
        var i = startIndex
        var quote: Char = '\u0000'
        while (i < xml.length) {
            val ch = xml[i]
            if (quote != '\u0000') {
                if (ch == quote) quote = '\u0000'
            } else {
                when (ch) {
                    '"', '\'' -> quote = ch
                    '>' -> return i
                }
            }
            i++
        }
        return -1
    }

    private data class AgentInfo(val id: String, val type: String, val name: String?)

    private sealed class Segment {
        data class Timed(val text: String, val absStart: Long, val absEnd: Long?) : Segment()
        data class Untimed(val text: String) : Segment()
        object Space : Segment()
    }

    private fun parseDom(xml: String): ParsedLyric {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            isExpandEntityReferences = false
            isValidating = false
            runCatching { isXIncludeAware = false }
            runCatching { setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            runCatching { setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
        }
        val builder = factory.newDocumentBuilder().apply {
            setEntityResolver { _, _ -> InputSource(StringReader("")) }
        }
        val doc = builder.parse(InputSource(StringReader(xml)))
        val root = doc.documentElement ?: return ParsedLyric()

        val tickRate = attr(root, "tickRate")?.toLongOrNull()?.takeIf { it > 0 } ?: 1_000L
        val frameRate = attr(root, "frameRate")?.toDoubleOrNull()?.takeIf { it > 0.0 } ?: 30.0
        val absoluteTiming = isAbsoluteTimingDialect(root)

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

        val rawBodyBegin = parseTimeMs(attr(body, "begin"), tickRate, frameRate)
        val rawBodyEnd = parseTimeMs(attr(body, "end"), tickRate, frameRate)
        val rawBodyDur = parseTimeMs(attr(body, "dur"), tickRate, frameRate)
        val bodyHasTiming = rawBodyBegin != null || rawBodyEnd != null || rawBodyDur != null
        val bodyBegin = rawBodyBegin ?: 0L
        val bodyEnd = resolveEndMs(rawBodyEnd, bodyBegin, rawBodyDur, limitEndMs = null)
        val bodyMode = (attr(body, "timeContainer") ?: "par").lowercase()

        walkContainer(
            container = body,
            containerBeginMs = bodyBegin,
            containerEndMs = bodyEnd,
            containerHasTiming = bodyHasTiming,
            containerMode = bodyMode,
            absoluteTiming = absoluteTiming,
            tickRate = tickRate,
            frameRate = frameRate,
            agents = agents,
            translationsByKey = translationsByKey,
            romajiByKey = romajiByKey,
            depth = 0,
            out = lines,
        )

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

    private fun walkContainer(
        container: Element,
        containerBeginMs: Long,
        containerEndMs: Long?,
        containerHasTiming: Boolean,
        containerMode: String,
        absoluteTiming: Boolean,
        tickRate: Long,
        frameRate: Double,
        agents: Map<String, AgentInfo>,
        translationsByKey: Map<String, String>,
        romajiByKey: Map<String, String>,
        depth: Int,
        out: MutableList<LyricLine>,
    ) {
        if (depth > MAX_XML_DEPTH) return
        val childElements = directChildElements(container)
        val isSeq = containerMode == "seq"
        val parOffset = if (absoluteTiming) 0L else containerBeginMs
        var seqCursor = containerBeginMs

        for (el in childElements) {
            val local = localNameOf(el.tagName)
            if (local != "div" && local != "p") {
                walkContainer(
                    container = el,
                    containerBeginMs = containerBeginMs,
                    containerEndMs = containerEndMs,
                    containerHasTiming = containerHasTiming,
                    containerMode = containerMode,
                    absoluteTiming = absoluteTiming,
                    tickRate = tickRate,
                    frameRate = frameRate,
                    agents = agents,
                    translationsByKey = translationsByKey,
                    romajiByKey = romajiByKey,
                    depth = depth + 1,
                    out = out,
                )
                continue
            }

            val rawBegin = parseTimeMs(attr(el, "begin"), tickRate, frameRate)
            val rawEnd = parseTimeMs(attr(el, "end"), tickRate, frameRate)
            val rawDur = parseTimeMs(attr(el, "dur"), tickRate, frameRate)

            val resolvedBegin: Long?
            val resolvedEnd: Long?
            if (isSeq) {
                resolvedBegin = seqCursor + (rawBegin ?: 0L)
                resolvedEnd = resolveEndMs(
                    explicitEndMs = rawEnd?.let { seqCursor + it },
                    startMs = resolvedBegin,
                    durMs = rawDur,
                    limitEndMs = containerEndMs,
                )
                seqCursor = resolvedEnd ?: resolvedBegin
            } else {
                resolvedBegin = when {
                    rawBegin != null -> parOffset + rawBegin
                    rawDur != null || rawEnd != null -> containerBeginMs
                    else -> null
                }
                resolvedEnd = resolveEndMs(
                    explicitEndMs = rawEnd?.let { parOffset + it },
                    startMs = resolvedBegin,
                    durMs = rawDur,
                    limitEndMs = containerEndMs,
                )
            }

            if (resolvedBegin != null && containerEndMs != null && resolvedBegin >= containerEndMs) {
                continue
            }
            if (resolvedBegin != null && resolvedEnd != null && resolvedEnd < resolvedBegin) {
                continue
            }

            if (local == "div") {
                val divBegin = resolvedBegin ?: containerBeginMs
                val divHasTiming = isSeq || containerHasTiming || rawBegin != null || rawEnd != null || rawDur != null
                val divMode = (attr(el, "timeContainer") ?: "par").lowercase()
                walkContainer(
                    container = el,
                    containerBeginMs = divBegin,
                    containerEndMs = resolvedEnd ?: containerEndMs,
                    containerHasTiming = divHasTiming,
                    containerMode = divMode,
                    absoluteTiming = absoluteTiming,
                    tickRate = tickRate,
                    frameRate = frameRate,
                    agents = agents,
                    translationsByKey = translationsByKey,
                    romajiByKey = romajiByKey,
                    depth = depth + 1,
                    out = out,
                )
            } else {
                emitParagraph(
                    pEl = el,
                    resolvedBeginMs = resolvedBegin,
                    resolvedEndMs = resolvedEnd,
                    containerOriginMs = containerBeginMs,
                    containerHasTiming = containerHasTiming,
                    absoluteTiming = absoluteTiming,
                    tickRate = tickRate,
                    frameRate = frameRate,
                    agents = agents,
                    translationsByKey = translationsByKey,
                    romajiByKey = romajiByKey,
                    out = out,
                )
            }
        }
    }

    /**
     * Apple Music / AMLL TTML declares `itunes` / `amll` namespaces or attributes and uses
     * absolute document timestamps on `<div>`, `<p>`, and `<span>`.
     * Standard W3C TTML strictly interprets `par` child timestamps relative to their parent's `begin`.
     */
    private fun isAbsoluteTimingDialect(root: Element): Boolean {
        val attrs = root.attributes ?: return false
        for (i in 0 until attrs.length) {
            val node = attrs.item(i)
            val name = node.nodeName.lowercase()
            val value = node.nodeValue.orEmpty().lowercase()
            if (name == "xmlns:itunes" || name.startsWith("itunes:") ||
                name == "xmlns:amll" || name.startsWith("amll:") ||
                value.contains("music.apple.com/lyric-ttml")
            ) {
                return true
            }
        }
        return false
    }

    private data class BgElement(
        val element: Element,
        val originMs: Long,
        val endMs: Long?,
        val hasExplicitTiming: Boolean,
    )

    private fun clampEnd(endMs: Long?, limitEndMs: Long?): Long? = when {
        endMs == null -> limitEndMs
        limitEndMs == null -> endMs
        else -> minOf(endMs, limitEndMs)
    }

    /**
     * Per TTML2, when both `end` and `dur` are specified, the active end is the earlier of
     * `end` and `begin + dur`, further clamped by the enclosing container's end time.
     */
    private fun resolveEndMs(
        explicitEndMs: Long?,
        startMs: Long?,
        durMs: Long?,
        limitEndMs: Long?,
    ): Long? {
        val durEndMs = if (durMs != null && startMs != null) startMs + durMs else null
        val ownEndMs = clampEnd(explicitEndMs, durEndMs)
        return clampEnd(ownEndMs, limitEndMs)
    }

    private fun emitParagraph(
        pEl: Element,
        resolvedBeginMs: Long?,
        resolvedEndMs: Long?,
        containerOriginMs: Long,
        containerHasTiming: Boolean,
        absoluteTiming: Boolean,
        tickRate: Long,
        frameRate: Double,
        agents: Map<String, AgentInfo>,
        translationsByKey: Map<String, String>,
        romajiByKey: Map<String, String>,
        out: MutableList<LyricLine>,
    ) {
        val role = resolveSingerRole(attr(pEl, "agent"), agents)
        val pKey = attr(pEl, "key")

        // Use the paragraph's own resolved begin or its parent container's origin as the
        // timing reference so child spans never double-add an implicit begin offset.
        val pOriginMs = resolvedBeginMs ?: containerOriginMs
        val lineEndMs = resolvedEndMs

        var inlineTranslation: String? = null
        var inlineRomaji: String? = null
        val bgElements = mutableListOf<BgElement>()
        val segments = mutableListOf<Segment>()

        fun walkMain(
            node: Node,
            parentBeginMs: Long,
            parentEndMs: Long?,
            parentMode: String,
            depth: Int,
        ) {
            if (depth > MAX_XML_DEPTH) return
            val isSeq = parentMode == "seq"
            val parOffset = if (absoluteTiming) 0L else parentBeginMs
            var seqCursor = parentBeginMs

            val children = node.childNodes
            for (i in 0 until children.length) {
                val child = children.item(i)
                when (child.nodeType) {
                    Node.TEXT_NODE, Node.CDATA_SECTION_NODE -> {
                        val normalized = normalizeSpaces(child.nodeValue.orEmpty())
                        if (normalized.isNotEmpty()) {
                            if (normalized == " ") {
                                segments.add(Segment.Space)
                            } else {
                                segments.add(Segment.Untimed(normalized))
                            }
                        }
                    }
                    Node.ELEMENT_NODE -> {
                        val el = child as Element
                        val local = localNameOf(el.tagName)
                        if (local == "br") {
                            segments.add(Segment.Space)
                            continue
                        }
                        if (local != "span") {
                            walkMain(el, parentBeginMs, parentEndMs, parentMode, depth + 1)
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
                            "x-bg" -> {
                                val rawBgBegin = parseTimeMs(attr(el, "begin"), tickRate, frameRate)
                                val rawBgEnd = parseTimeMs(attr(el, "end"), tickRate, frameRate)
                                val rawBgDur = parseTimeMs(attr(el, "dur"), tickRate, frameRate)
                                val hasExplicitBgTiming = rawBgBegin != null || rawBgEnd != null || rawBgDur != null
                                val rawBgStart = when {
                                    isSeq -> seqCursor + (rawBgBegin ?: 0L)
                                    rawBgBegin != null -> parOffset + rawBgBegin
                                    else -> parentBeginMs
                                }
                                val rawBgEndAbs = rawBgEnd?.let { if (isSeq) seqCursor + it else parOffset + it }
                                val clampedBgEnd = resolveEndMs(
                                    explicitEndMs = rawBgEndAbs,
                                    startMs = rawBgStart,
                                    durMs = rawBgDur,
                                    limitEndMs = parentEndMs,
                                )
                                if (isSeq) seqCursor = clampedBgEnd ?: rawBgStart
                                if (parentEndMs != null && rawBgStart >= parentEndMs) continue
                                if (clampedBgEnd != null && clampedBgEnd < rawBgStart) continue
                                if (rawBgStart < parentBeginMs && clampedBgEnd != null && clampedBgEnd <= parentBeginMs) continue
                                val clampedBgStart = maxOf(rawBgStart, parentBeginMs)
                                bgElements.add(BgElement(el, clampedBgStart, clampedBgEnd, hasExplicitBgTiming))
                            }
                            else -> {
                                val rawBegin = parseTimeMs(attr(el, "begin"), tickRate, frameRate)
                                val rawEnd = parseTimeMs(attr(el, "end"), tickRate, frameRate)
                                val rawDur = parseTimeMs(attr(el, "dur"), tickRate, frameRate)
                                val hasTiming = rawBegin != null || rawDur != null || rawEnd != null

                                val spanBegin: Long?
                                val spanEnd: Long?
                                if (isSeq && hasTiming) {
                                    val rawSpanBegin = seqCursor + (rawBegin ?: 0L)
                                    val clampedEnd = resolveEndMs(
                                        explicitEndMs = rawEnd?.let { seqCursor + it },
                                        startMs = rawSpanBegin,
                                        durMs = rawDur,
                                        limitEndMs = parentEndMs,
                                    )
                                    seqCursor = clampedEnd ?: rawSpanBegin
                                    if (parentEndMs != null && rawSpanBegin >= parentEndMs) continue
                                    if (clampedEnd != null && clampedEnd < rawSpanBegin) continue
                                    if (rawSpanBegin < parentBeginMs && clampedEnd != null && clampedEnd <= parentBeginMs) continue
                                    spanBegin = maxOf(rawSpanBegin, parentBeginMs)
                                    spanEnd = clampedEnd
                                } else if (hasTiming) {
                                    val rawSpanBegin = if (rawBegin != null) parOffset + rawBegin else parentBeginMs
                                    val clampedEnd = resolveEndMs(
                                        explicitEndMs = rawEnd?.let { parOffset + it },
                                        startMs = rawSpanBegin,
                                        durMs = rawDur,
                                        limitEndMs = parentEndMs,
                                    )
                                    if (parentEndMs != null && rawSpanBegin >= parentEndMs) continue
                                    if (clampedEnd != null && clampedEnd < rawSpanBegin) continue
                                    if (rawSpanBegin < parentBeginMs && clampedEnd != null && clampedEnd <= parentBeginMs) continue
                                    spanBegin = maxOf(rawSpanBegin, parentBeginMs)
                                    spanEnd = clampedEnd
                                } else {
                                    spanBegin = null
                                    spanEnd = null
                                }

                                val hasNestedSpecialOrTimedSpan = hasDescendantSpecialOrTimedSpan(el)
                                if (spanBegin != null && !hasNestedSpecialOrTimedSpan) {
                                    val wordText = normalizeSpaces(el.textContent.orEmpty())
                                    if (wordText.isNotEmpty()) {
                                        if (wordText == " ") {
                                            segments.add(Segment.Space)
                                        } else {
                                            segments.add(Segment.Timed(wordText, spanBegin, spanEnd))
                                        }
                                    }
                                } else {
                                    val childMode = (attr(el, "timeContainer") ?: "par").lowercase()
                                    walkMain(
                                        node = el,
                                        parentBeginMs = spanBegin ?: parentBeginMs,
                                        parentEndMs = spanEnd ?: parentEndMs,
                                        parentMode = childMode,
                                        depth = depth + 1,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        val pMode = (attr(pEl, "timeContainer") ?: "par").lowercase()
        walkMain(pEl, pOriginMs, lineEndMs, pMode, depth = 0)

        val lineStartMs = resolvedBeginMs
            ?: segments.filterIsInstance<Segment.Timed>().minOfOrNull { it.absStart }
            ?: if (containerHasTiming) containerOriginMs else null
        val translation = inlineTranslation ?: pKey?.let { translationsByKey[it] }
        val romaji = inlineRomaji ?: pKey?.let { romajiByKey[it] }

        var emittedMain = false
        if (lineStartMs != null) {
            val (finalText, finalWords) = buildTextAndWords(segments, lineStartMs, lineEndMs)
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
                emittedMain = true
            }
        }

        val bgFallbackTrans = if (!emittedMain) translation else null
        val bgFallbackRoma = if (!emittedMain) romaji else null
        for (bg in bgElements) {
            emitBackgroundVocal(
                bgEl = bg.element,
                bgOriginMs = bg.originMs,
                bgEnd = bg.endMs,
                hasExplicitBgTiming = bg.hasExplicitTiming,
                role = role,
                absoluteTiming = absoluteTiming,
                fallbackTranslation = bgFallbackTrans,
                fallbackRomaji = bgFallbackRoma,
                tickRate = tickRate,
                frameRate = frameRate,
                out = out,
            )
        }
    }

    private fun emitBackgroundVocal(
        bgEl: Element,
        bgOriginMs: Long,
        bgEnd: Long?,
        hasExplicitBgTiming: Boolean,
        role: SingerRole,
        absoluteTiming: Boolean,
        fallbackTranslation: String?,
        fallbackRomaji: String?,
        tickRate: Long,
        frameRate: Double,
        out: MutableList<LyricLine>,
    ) {
        var bgTrans: String? = null
        var bgRoma: String? = null
        val segments = mutableListOf<Segment>()

        fun walkBg(
            node: Node,
            parentBeginMs: Long,
            parentEndMs: Long?,
            parentMode: String,
            depth: Int,
        ) {
            if (depth > MAX_XML_DEPTH) return
            val isSeq = parentMode == "seq"
            val parOffset = if (absoluteTiming) 0L else parentBeginMs
            var seqCursor = parentBeginMs

            val children = node.childNodes
            for (i in 0 until children.length) {
                val child = children.item(i)
                when (child.nodeType) {
                    Node.TEXT_NODE, Node.CDATA_SECTION_NODE -> {
                        val norm = normalizeSpaces(child.nodeValue.orEmpty())
                        if (norm.isNotEmpty()) {
                            if (norm == " ") segments.add(Segment.Space)
                            else segments.add(Segment.Untimed(norm))
                        }
                    }
                    Node.ELEMENT_NODE -> {
                        val el = child as Element
                        if (localNameOf(el.tagName) == "br") {
                            segments.add(Segment.Space)
                            continue
                        }
                        when (attr(el, "role")?.lowercase()) {
                            "x-translation" -> bgTrans = normalizeSpaces(el.textContent.orEmpty()).trim().takeIf { it.isNotEmpty() }
                            "x-roman", "x-romaji" -> bgRoma = normalizeSpaces(el.textContent.orEmpty()).trim().takeIf { it.isNotEmpty() }
                            else -> {
                                val rawBegin = parseTimeMs(attr(el, "begin"), tickRate, frameRate)
                                val rawEnd = parseTimeMs(attr(el, "end"), tickRate, frameRate)
                                val rawDur = parseTimeMs(attr(el, "dur"), tickRate, frameRate)
                                val hasTiming = rawBegin != null || rawDur != null || rawEnd != null

                                val spanBegin: Long?
                                val spanEnd: Long?
                                if (isSeq && hasTiming) {
                                    val rawSpanBegin = seqCursor + (rawBegin ?: 0L)
                                    val clampedEnd = resolveEndMs(
                                        explicitEndMs = rawEnd?.let { seqCursor + it },
                                        startMs = rawSpanBegin,
                                        durMs = rawDur,
                                        limitEndMs = parentEndMs,
                                    )
                                    seqCursor = clampedEnd ?: rawSpanBegin
                                    if (parentEndMs != null && rawSpanBegin >= parentEndMs) continue
                                    if (clampedEnd != null && clampedEnd < rawSpanBegin) continue
                                    if (rawSpanBegin < parentBeginMs && clampedEnd != null && clampedEnd <= parentBeginMs) continue
                                    spanBegin = maxOf(rawSpanBegin, parentBeginMs)
                                    spanEnd = clampedEnd
                                } else if (hasTiming) {
                                    val rawSpanBegin = if (rawBegin != null) parOffset + rawBegin else parentBeginMs
                                    val clampedEnd = resolveEndMs(
                                        explicitEndMs = rawEnd?.let { parOffset + it },
                                        startMs = rawSpanBegin,
                                        durMs = rawDur,
                                        limitEndMs = parentEndMs,
                                    )
                                    if (parentEndMs != null && rawSpanBegin >= parentEndMs) continue
                                    if (clampedEnd != null && clampedEnd < rawSpanBegin) continue
                                    if (rawSpanBegin < parentBeginMs && clampedEnd != null && clampedEnd <= parentBeginMs) continue
                                    spanBegin = maxOf(rawSpanBegin, parentBeginMs)
                                    spanEnd = clampedEnd
                                } else {
                                    spanBegin = null
                                    spanEnd = null
                                }

                                if (spanBegin != null && !hasDescendantSpecialOrTimedSpan(el)) {
                                    val txt = normalizeSpaces(el.textContent.orEmpty())
                                    if (txt.isNotEmpty()) {
                                        if (txt == " ") segments.add(Segment.Space)
                                        else segments.add(Segment.Timed(txt, spanBegin, spanEnd))
                                    }
                                } else {
                                    val childMode = (attr(el, "timeContainer") ?: "par").lowercase()
                                    walkBg(
                                        node = el,
                                        parentBeginMs = spanBegin ?: parentBeginMs,
                                        parentEndMs = spanEnd ?: parentEndMs,
                                        parentMode = childMode,
                                        depth = depth + 1,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        val bgMode = (attr(bgEl, "timeContainer") ?: "par").lowercase()
        walkBg(bgEl, bgOriginMs, bgEnd, bgMode, depth = 0)

        val actualBgStart = if (hasExplicitBgTiming) {
            bgOriginMs
        } else {
            segments.filterIsInstance<Segment.Timed>().minOfOrNull { it.absStart } ?: bgOriginMs
        }

        val (text, bgWords) = buildTextAndWords(segments, actualBgStart, bgEnd)
        if (text.isNotEmpty()) {
            out.add(
                LyricLine(
                    timeMs = actualBgStart,
                    text = text,
                    translation = bgTrans ?: fallbackTranslation,
                    romaji = bgRoma ?: fallbackRomaji,
                    words = bgWords,
                    singerRole = role,
                    isBackgroundVocal = true,
                )
            )
        }
    }

    /**
     * Assemble final line text and word-level timing from ordered [segments].
     * Preserves ALL mixed untimed text alongside timed spans in exact document order while
     * collapsing inter-element whitespace onto preceding words.
     */
    private fun buildTextAndWords(
        segments: List<Segment>,
        lineStartMs: Long,
        lineEndMs: Long?,
    ): Pair<String, List<LyricWord>?> {
        if (segments.isEmpty()) return "" to null
        val hasAnyTimed = segments.any { it is Segment.Timed }

        if (!hasAnyTimed) {
            val sb = StringBuilder()
            for (seg in segments) {
                when (seg) {
                    is Segment.Space -> if (sb.isNotEmpty() && !sb.endsWith(' ')) sb.append(' ')
                    is Segment.Untimed -> sb.append(seg.text)
                    is Segment.Timed -> sb.append(seg.text)
                }
            }
            return sb.toString().trim() to null
        }

        // Collapse pure whitespace segments onto the preceding content segment so
        // inter-span spaces (e.g. `<span>Hello</span> <span>world</span>`) stay attached
        // to the preceding word without creating empty words.
        val compacted = mutableListOf<Segment>()
        for (seg in segments) {
            if (seg is Segment.Space) {
                val prev = compacted.lastOrNull() ?: continue
                when (prev) {
                    is Segment.Timed -> if (!prev.text.endsWith(" ")) {
                        compacted[compacted.lastIndex] = prev.copy(text = prev.text + " ")
                    }
                    is Segment.Untimed -> if (!prev.text.endsWith(" ")) {
                        compacted[compacted.lastIndex] = prev.copy(text = prev.text + " ")
                    }
                    Segment.Space -> Unit
                }
            } else {
                compacted.add(seg)
            }
        }
        if (compacted.isEmpty()) return "" to null

        val words = mutableListOf<LyricWord>()
        var cursorAbsMs = lineStartMs

        for (idx in compacted.indices) {
            val seg = compacted[idx]
            val isFirst = idx == 0
            val isLast = idx == compacted.lastIndex
            when (seg) {
                is Segment.Timed -> {
                    var txt = seg.text
                    if (isFirst) txt = txt.trimStart()
                    if (isLast) txt = txt.trimEnd()
                    if (txt.isEmpty()) continue
                    val clampedStart = maxOf(seg.absStart, lineStartMs)
                    if (lineEndMs != null && clampedStart >= lineEndMs) continue
                    val nextTimedStart = nextTimedStartAfter(compacted, idx)
                    val rawAbsEnd = seg.absEnd ?: nextTimedStart ?: lineEndMs ?: (clampedStart + 250L)
                    val absEnd = clampEnd(rawAbsEnd, lineEndMs) ?: rawAbsEnd
                    val relStart = clampedStart - lineStartMs
                    val dur = if (lineEndMs != null) {
                        val maxDur = (lineEndMs - clampedStart).coerceAtLeast(0L)
                        (absEnd - clampedStart).coerceAtLeast(minOf(30L, maxDur)).coerceAtMost(maxDur)
                    } else {
                        (absEnd - clampedStart).coerceAtLeast(30L)
                    }
                    words.add(LyricWord(text = txt, startTime = relStart, duration = dur))
                    cursorAbsMs = maxOf(cursorAbsMs, clampedStart + dur)
                }
                is Segment.Untimed -> {
                    var txt = seg.text
                    if (isFirst) txt = txt.trimStart()
                    if (isLast) txt = txt.trimEnd()
                    if (txt.isEmpty()) continue
                    val nextTimedStart = nextTimedStartAfter(compacted, idx)
                    val absStart = if (lineEndMs != null) minOf(cursorAbsMs, lineEndMs) else cursorAbsMs
                    val rawAbsEnd = nextTimedStart ?: lineEndMs ?: (absStart + 250L)
                    val absEnd = clampEnd(rawAbsEnd, lineEndMs) ?: rawAbsEnd
                    val relStart = (absStart - lineStartMs).coerceAtLeast(0L)
                    val dur = if (lineEndMs != null) {
                        val maxDur = (lineEndMs - absStart).coerceAtLeast(0L)
                        (absEnd - absStart).coerceAtLeast(minOf(30L, maxDur)).coerceAtMost(maxDur)
                    } else {
                        (absEnd - absStart).coerceAtLeast(30L)
                    }
                    words.add(LyricWord(text = txt, startTime = relStart, duration = dur))
                    cursorAbsMs = maxOf(cursorAbsMs, absStart + dur)
                }
                Segment.Space -> Unit
            }
        }

        val finalWords = words.takeIf { it.isNotEmpty() }?.let { list ->
            val last = list.last()
            val trimmedLast = last.text.trimEnd()
            if (trimmedLast.isEmpty() && list.size > 1) list.dropLast(1)
            else list.dropLast(1) + last.copy(text = trimmedLast)
        }
        val finalText = finalWords?.joinToString(separator = "") { it.text }?.trim().orEmpty()
        return finalText to finalWords
    }

    private fun nextTimedStartAfter(segments: List<Segment>, index: Int): Long? {
        for (j in (index + 1) until segments.size) {
            val s = segments[j]
            if (s is Segment.Timed) return s.absStart
        }
        return null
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
            val hoursStr = m.groupValues[1]
            val hours = if (hoursStr.isEmpty()) 0L else hoursStr.toLongOrNull() ?: return null
            val minutes = m.groupValues[2].toLongOrNull() ?: return null
            val seconds = m.groupValues[3].toLongOrNull() ?: return null
            val millis = parseFractionMillis(m.groupValues[4]) ?: return null
            if (hours > MAX_TIME_MS / 3_600_000L) return null
            val total = ((hours * 3600L + minutes * 60L + seconds) * 1000L) + millis
            return total.takeIf { it in 0L..MAX_TIME_MS }
        }
        METRIC_TIME_REGEX.matchEntire(text)?.let { m ->
            val value = m.groupValues[1].toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 } ?: return null
            val computed = when (m.groupValues[2].lowercase()) {
                "h" -> value * 3_600_000.0
                "m" -> value * 60_000.0
                "s" -> value * 1_000.0
                "ms" -> value
                "f" -> value * 1_000.0 / frameRate
                "t" -> value * 1_000.0 / tickRate.toDouble()
                else -> null
            } ?: return null
            if (!computed.isFinite() || computed < 0.0 || computed > MAX_TIME_MS.toDouble()) return null
            return computed.roundToLong()
        }
        SEC_ONLY_TIME_REGEX.matchEntire(text)?.let { m ->
            val seconds = m.groupValues[1].toLongOrNull() ?: return null
            val millis = parseFractionMillis(m.groupValues[2]) ?: return null
            if (seconds > MAX_TIME_MS / 1_000L) return null
            val total = seconds * 1000L + millis
            return total.takeIf { it in 0L..MAX_TIME_MS }
        }
        return null
    }

    private fun parseFractionMillis(frac: String): Long? {
        if (frac.isEmpty()) return 0L
        return when (frac.length) {
            1 -> frac.toLongOrNull()?.times(100L)
            2 -> frac.toLongOrNull()?.times(10L)
            3 -> frac.toLongOrNull()
            else -> frac.substring(0, 3).toLongOrNull()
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

    private fun directChildElements(node: Node): List<Element> {
        val children = node.childNodes
        val result = ArrayList<Element>(children.length)
        for (i in 0 until children.length) {
            val child = children.item(i)
            if (child.nodeType == Node.ELEMENT_NODE) {
                result.add(child as Element)
            }
        }
        return result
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
        val stack = ArrayDeque<Node>()
        stack.addLast(root)
        while (stack.isNotEmpty()) {
            val current = stack.removeLast()
            val children = current.childNodes
            for (i in children.length - 1 downTo 0) {
                val child = children.item(i)
                if (child.nodeType == Node.ELEMENT_NODE) {
                    val el = child as Element
                    stack.addLast(el)
                }
            }
            if (current !== root && current.nodeType == Node.ELEMENT_NODE) {
                val el = current as Element
                if (localNameOf(el.tagName) == target) result.add(el)
            }
        }
        return result
    }

    private fun hasDescendantSpecialOrTimedSpan(el: Element): Boolean {
        for (span in findAllDescendants(el, "span")) {
            val role = attr(span, "role")?.lowercase()
            if (role in setOf("x-bg", "x-translation", "x-roman", "x-romaji")) return true
            if (attr(span, "begin") != null || attr(span, "dur") != null) return true
        }
        return false
    }

    private fun normalizeSpaces(text: String): String =
        text.replace('\r', ' ').replace('\n', ' ').replace(MULTI_SPACE_REGEX, " ")
}
