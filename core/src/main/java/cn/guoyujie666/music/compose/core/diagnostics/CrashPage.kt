package cn.guoyujie666.music.compose.core.diagnostics

import cn.guoyujie666.music.compose.core.R

/** Presentation only. Clipboard and storage always use the original, redacted report. */
data class CrashPage(
    val report: CrashReport? = null,
    val index: Int = 0,
    val count: Int = 0,
    val justCrashed: Boolean = false,
) {
    val details = report?.let(::CrashDetails)
}

class CrashDetails(report: CrashReport) {
    val time = report.time.take(19)
    val fields: List<Pair<Int, String>>
    val exception: String
    val message: String
    val stack: List<CrashLine>

    init {
        val header = report.text.substringBefore("\n\n", "").lines().drop(1)
        val labels = mapOf(
            "App" to R.string.crash_app,
            "Device" to R.string.crash_device,
            "System" to R.string.crash_system,
            "ABI" to R.string.crash_abi,
            "Thread" to R.string.crash_thread,
        )
        fields = header.mapNotNull { line ->
            val label = labels[line.substringBefore(':')] ?: return@mapNotNull null
            label to line.substringAfter(':').trim()
        }
        // Preserve unrecognised/older formats verbatim in the trace.
        val trace = if (fields.size == header.size && fields.isNotEmpty()) {
            report.text.substringAfter("\n\n")
        } else report.text
        val firstLine = trace.substringBefore('\n')
        exception = firstLine.substringBefore(':').substringAfterLast('.').take(120)
        message = firstLine.substringAfter(':', "").trim()
        stack = trace.trimEnd().lineSequence().mapIndexed { index, line -> CrashLine(line, index == 0) }.toList()
    }
}

/** Keep source locations out of the long, wrapping fully qualified method name. */
class CrashLine(val raw: String, first: Boolean) {
    val highlight = first || raw.startsWith("Caused by:") || raw.startsWith("Suppressed:")
    val text: String
    val location: String?

    init {
        val frame = raw.trimStart()
        val split = frame.lastIndexOf('(')
        if (frame.startsWith("at ") && split > 3 && split < frame.length - 2 && frame.endsWith(')')) {
            text = frame.substring(3, split)
            location = frame.substring(split + 1, frame.lastIndex)
        } else {
            text = raw
            location = null
        }
    }
}
