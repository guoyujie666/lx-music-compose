package cn.guoyujie666.music.compose.core.diagnostics

import android.app.ActivityManager
import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

private const val MAX_REPORTS = 5
private const val MAX_CHARS = 32 * 1024
private val url = Regex("""(?i)https?://\S+""")
private val secret = Regex("""(?i)\b(authorization|cookie|token|password|api[_-]?key)\s*[:=]\s*[^\r\n]*""")

data class CrashReport(val time: String, val text: String) {
    fun copyToClipboard(context: Context): Boolean = runCatching {
        val clip = ClipData.newPlainText("LX Music crash", text)
        if (Build.VERSION.SDK_INT >= 33) {
            clip.description.extras = android.os.PersistableBundle().apply {
                putBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE, true)
            }
        }
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
    }.isSuccess
}

class CrashReports internal constructor(private val directory: File) {
    constructor(context: Context) : this(File(context.noBackupFilesDir, "crashes"))

    private val pending = File(directory, "unread")
    internal fun hasPending() = pending.isFile
    internal fun markRead() = pending.delete()

    private fun files() = directory.listFiles().orEmpty()
        .filter { it.extension == "log" && it.nameWithoutExtension.toLongOrNull() != null }
        .sortedByDescending { it.nameWithoutExtension.toLong() }

    internal fun load(): List<CrashReport> =
        files().take(MAX_REPORTS).mapNotNull { file ->
            try {
                val text = file.readText()
                if (text.isBlank()) null else CrashReport(text.substringBefore('\n'), text)
            } catch (_: IOException) {
                null
            }
        }

    internal fun clear(): Boolean {
        markRead()
        return files().map { it.delete() }.all { it }
    }

    // The process may exit as soon as the previous handler is called. Do not queue this write.
    internal fun record(now: Long, environment: String, thread: Thread, error: Throwable) {
        directory.mkdirs()
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS Z", Locale.US).format(Date(now))
        val report = buildString {
            appendLine(time)
            appendLine(environment)
            appendLine("Thread: ${thread.name.take(120)} (#${thread.id})")
            appendLine()
            // Bound the work before formatting, including when the crash itself is a stack overflow.
            fun appendError(e: Throwable, prefix: String, depth: Int) {
                if (length >= MAX_CHARS || depth >= 12) {
                    appendLine("… [truncated]")
                    return
                }
                append(prefix).append(e.javaClass.name)
                e.message?.let { append(": ").append(it.take(1024)) }
                appendLine()
                val frames = e.stackTrace
                for (i in 0 until minOf(frames.size, 96)) {
                    if (length >= MAX_CHARS) break
                    appendLine("    at ${frames[i]}")
                }
                if (frames.size > 96) appendLine("    … ${frames.size - 96} more")
                e.cause?.let { appendError(it, "Caused by: ", depth + 1) }
                for (suppressed in e.suppressed.take(3)) {
                    if (length >= MAX_CHARS) break
                    appendError(suppressed, "Suppressed: ", depth + 1)
                }
            }
            appendError(error, "", 0)
        }
        val sanitized = report.take(MAX_CHARS).replace(url, "[URL]").replace(secret, "$1=[redacted]")
        val temp = File(directory, "pending.tmp")
        temp.writeText(if (report.length > MAX_CHARS) "$sanitized\n… [truncated]" else sanitized)
        if (temp.renameTo(File(directory, "$now.log"))) {
            pending.createNewFile()
            files().drop(MAX_REPORTS).forEach { it.delete() }
        }
    }

    companion object {
        // Run outside the UI click callback so the normal uncaught exception path is exercised.
        fun triggerTestCrash() {
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                throw IllegalStateException("LX Music · intentional crash test / 手动崩溃测试")
            }
        }

        fun inViewerProcess(context: Context): Boolean {
            val name = if (Build.VERSION.SDK_INT >= 28) Application.getProcessName() else {
                context.getSystemService(ActivityManager::class.java).runningAppProcesses
                    ?.firstOrNull { it.pid == android.os.Process.myPid() }?.processName
            }
            return name == "${context.packageName}:crash"
        }

        fun install(context: Context, version: String, code: Int) {
            val previous = Thread.getDefaultUncaughtExceptionHandler() ?: return
            if (previous is CrashHandler) return
            val environment = "App: ${context.packageName} $version ($code)\n" +
                "Device: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})\n" +
                "System: Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ${Build.DISPLAY}\n" +
                "ABI: ${Build.SUPPORTED_ABIS.joinToString()}"
            Thread.setDefaultUncaughtExceptionHandler(CrashHandler(previous) { thread, error ->
                CrashReports(context).record(System.currentTimeMillis(), environment, thread, error)
                CrashActivity.open(context)
            })
        }
    }
}

internal class CrashHandler(
    private val previous: Thread.UncaughtExceptionHandler,
    private val record: (Thread, Throwable) -> Unit,
) : Thread.UncaughtExceptionHandler {
    private val writing = AtomicBoolean()

    override fun uncaughtException(thread: Thread, error: Throwable) {
        try {
            if (writing.compareAndSet(false, true)) runCatching { record(thread, error) }
        } finally {
            previous.uncaughtException(thread, error)
        }
    }
}
