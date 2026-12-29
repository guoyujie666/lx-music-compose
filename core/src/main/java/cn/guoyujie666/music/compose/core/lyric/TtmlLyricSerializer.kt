package cn.guoyujie666.music.compose.core.lyric

import java.util.Locale

/**
 * Serializes [ParsedLyric] into standard W3C + Apple Music / AMLL compatible TTML
 * (`<tt xmlns="http://www.w3.org/ns/ttml" ... itunes:timing="Word">`) for embedding into
 * downloaded MP3/FLAC audio tags, as well as clean standard line-by-line LRC.
 */
object TtmlLyricSerializer {

    fun serialize(parsed: ParsedLyric): String? {
        val timed = parsed.lines.filter { it.timeMs != Long.MAX_VALUE && it.text.isNotBlank() }
        if (timed.isEmpty()) return null

        val hasWords = timed.any { !it.words.isNullOrEmpty() }
        val hasFemaleAgent = timed.any { it.singerRole == SingerRole.Female }
        val hasChorusAgent = timed.any { it.singerRole == SingerRole.Chorus }
        val lastEndMs = computeTotalDurationMs(timed)
        val firstStartMs = timed.first().timeMs.coerceAtLeast(0L)

        val sb = StringBuilder(timed.size * 128 + 384)
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        sb.append("<tt xmlns=\"http://www.w3.org/ns/ttml\" ")
        sb.append("xmlns:ttm=\"http://www.w3.org/ns/ttml#metadata\" ")
        sb.append("xmlns:itunes=\"http://music.apple.com/lyric-ttml-internal\" ")
        sb.append("itunes:timing=\"").append(if (hasWords) "Word" else "Line").append("\">\n")

        sb.append("  <head>\n")
        sb.append("    <metadata>\n")
        parsed.title?.takeIf { it.isNotBlank() }?.let { title ->
            sb.append("      <ttm:title>").append(escapeXml(title)).append("</ttm:title>\n")
        }
        sb.append("      <ttm:agent type=\"person\" xml:id=\"v1\"")
        val artist = parsed.artist?.takeIf { it.isNotBlank() }
        if (artist != null) {
            sb.append("><ttm:name type=\"full\">").append(escapeXml(artist)).append("</ttm:name></ttm:agent>\n")
        } else {
            sb.append("/>\n")
        }
        if (hasFemaleAgent) {
            sb.append("      <ttm:agent type=\"person\" xml:id=\"v2\"/>\n")
        }
        if (hasChorusAgent) {
            sb.append("      <ttm:agent type=\"group\" xml:id=\"v3\"/>\n")
        }
        sb.append("    </metadata>\n")
        sb.append("  </head>\n")

        sb.append("  <body dur=\"").append(formatTtmlTime(lastEndMs)).append("\">\n")
        sb.append("    <div begin=\"").append(formatTtmlTime(firstStartMs))
            .append("\" end=\"").append(formatTtmlTime(lastEndMs)).append("\">\n")

        for (i in timed.indices) {
            val line = timed[i]
            val pBegin = line.timeMs.coerceAtLeast(0L)
            val nextStart = timed.getOrNull(i + 1)?.timeMs?.takeIf { it > pBegin }
            val pEnd = computeLineEndMs(line, nextStart)
            val agent = when (line.singerRole) {
                SingerRole.Female -> "v2"
                SingerRole.Chorus -> "v3"
                else -> "v1"
            }

            sb.append("      <p begin=\"").append(formatTtmlTime(pBegin))
                .append("\" end=\"").append(formatTtmlTime(pEnd))
                .append("\" ttm:agent=\"").append(agent)
                .append("\" itunes:key=\"L").append(i + 1).append("\">")

            if (line.isBackgroundVocal) {
                sb.append("<span ttm:role=\"x-bg\" begin=\"").append(formatTtmlTime(pBegin))
                    .append("\" end=\"").append(formatTtmlTime(pEnd)).append("\">")
            }

            val words = line.words
            if (!words.isNullOrEmpty()) {
                for (word in words) {
                    val wBegin = (pBegin + word.startTime).coerceAtLeast(pBegin)
                    val wEnd = (wBegin + word.duration.coerceAtLeast(1L)).coerceAtLeast(wBegin + 1L)
                    sb.append("<span begin=\"").append(formatTtmlTime(wBegin))
                        .append("\" end=\"").append(formatTtmlTime(wEnd)).append("\">")
                        .append(escapeXml(word.text))
                        .append("</span>")
                }
            } else {
                sb.append(escapeXml(line.text))
            }

            line.translation?.takeIf { it.isNotBlank() }?.let { trans ->
                sb.append("<span ttm:role=\"x-translation\">")
                    .append(escapeXml(trans))
                    .append("</span>")
            }
            line.romaji?.takeIf { it.isNotBlank() }?.let { roma ->
                sb.append("<span ttm:role=\"x-roman\">")
                    .append(escapeXml(roma))
                    .append("</span>")
            }

            if (line.isBackgroundVocal) {
                sb.append("</span>")
            }
            sb.append("</p>\n")
        }

        sb.append("    </div>\n")
        sb.append("  </body>\n")
        sb.append("</tt>")
        return sb.toString()
    }

    fun serializeStandardLrc(parsed: ParsedLyric): String? {
        val timed = parsed.lines.filter { it.timeMs != Long.MAX_VALUE && it.text.isNotBlank() }
        if (timed.isEmpty()) return null

        val mainOut = ArrayList<String>(timed.size)
        val transOut = ArrayList<String>()
        for (line in timed) {
            val tag = formatLrcTag(line.timeMs)
            mainOut.add("$tag${line.text}")
            line.translation?.takeIf { it.isNotBlank() }?.let { trans ->
                transOut.add("$tag$trans")
            }
        }
        return if (transOut.isNotEmpty()) {
            (mainOut + transOut).joinToString("\n")
        } else {
            mainOut.joinToString("\n")
        }
    }

    internal fun formatTtmlTime(ms: Long): String {
        val safe = ms.coerceAtLeast(0L)
        val hours = safe / 3_600_000L
        val minutes = (safe % 3_600_000L) / 60_000L
        val seconds = (safe % 60_000L) / 1_000L
        val millis = safe % 1_000L
        return if (hours > 0L) {
            String.format(Locale.US, "%02d:%02d:%02d.%03d", hours, minutes, seconds, millis)
        } else {
            String.format(Locale.US, "%02d:%02d.%03d", minutes, seconds, millis)
        }
    }

    private fun formatLrcTag(ms: Long): String {
        val safe = ms.coerceAtLeast(0L)
        val totalCs = safe / 10L
        val cs = totalCs % 100L
        val totalSec = totalCs / 100L
        val sec = totalSec % 60L
        val min = totalSec / 60L
        return String.format(Locale.US, "[%02d:%02d.%02d]", min, sec, cs)
    }

    private fun computeLineEndMs(line: LyricLine, nextStartMs: Long?): Long {
        val pBegin = line.timeMs.coerceAtLeast(0L)
        val wordEnd = line.words
            ?.maxOfOrNull { pBegin + it.startTime + it.duration.coerceAtLeast(1L) }
        val fallbackEnd = nextStartMs ?: (pBegin + 4_000L)
        return maxOf(wordEnd ?: fallbackEnd, pBegin + 100L)
    }

    private fun computeTotalDurationMs(timed: List<LyricLine>): Long {
        var maxEnd = 0L
        for (i in timed.indices) {
            val nextStart = timed.getOrNull(i + 1)?.timeMs?.takeIf { it > timed[i].timeMs }
            val end = computeLineEndMs(timed[i], nextStart)
            if (end > maxEnd) maxEnd = end
        }
        return maxEnd.coerceAtLeast(1_000L)
    }

    private fun escapeXml(text: String): String {
        val sb = StringBuilder(text.length + 8)
        for (ch in text) {
            when (ch) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '"' -> sb.append("&quot;")
                '\'' -> sb.append("&apos;")
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }
}
