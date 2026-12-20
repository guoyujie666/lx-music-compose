package cn.guoyujie666.music.compose.core.diagnostics

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.util.Log
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import cn.guoyujie666.music.compose.core.R
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Runs in :crash. Never start the player or transfer diagnostics through Binder. */
class CrashActivity : ComponentActivity() {
    // Each APK supplies its own UI toolkit. Core never needs to load either Material library.
    interface Host {
        fun showCrashPage(activity: CrashActivity)
    }

    private val store by lazy { CrashReports(this) }
    private val starting by lazy { File(noBackupFilesDir, "crash-viewer-starting") }
    private var reports = emptyList<CrashReport>()
    private val current = MutableStateFlow(CrashPage())
    val page = current.asStateFlow()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        reports = store.load()
        val index = savedInstanceState?.getInt("index")?.takeIf { it in reports.indices } ?: 0
        val crashed = savedInstanceState?.getBoolean("crashed")
            ?: (intent.getBooleanExtra("crashed", false) || store.hasPending())
        current.value = CrashPage(reports.getOrNull(index), index, reports.size, crashed)

        // Composition can fail after setContent returns. If the last attempt never reached
        // the screen, the next launch must still let the user copy the report.
        val host = application as? Host
        if (host != null && !starting.exists()) {
            runCatching { starting.createNewFile() }
            try {
                host.showCrashPage(this)
                return
            } catch (e: Exception) {
                Log.w("CrashActivity", "Could not create crash UI", e)
            } catch (e: LinkageError) {
                Log.w("CrashActivity", "Crash UI unavailable", e)
            }
        }
        showBasicReport()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            starting.delete()
            if (current.value.justCrashed) store.markRead()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("index", current.value.index)
        outState.putBoolean("crashed", current.value.justCrashed)
        super.onSaveInstanceState(outState)
    }

    fun selectReport(index: Int) {
        if (reports.isEmpty()) return
        val next = index.mod(reports.size)
        current.value = CrashPage(reports[next], next, reports.size)
    }

    fun copyReport() {
        val copied = current.value.report?.copyToClipboard(this) ?: return
        Toast.makeText(this, if (copied) R.string.crash_copied else R.string.crash_copy_failed, Toast.LENGTH_SHORT).show()
    }

    fun clearReports() {
        if (!store.clear()) Toast.makeText(this, R.string.crash_clear_failed, Toast.LENGTH_SHORT).show()
        reports = store.load()
        current.value = CrashPage(reports.firstOrNull(), 0, reports.size)
    }

    private fun showBasicReport() {
        val report = current.value.report
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val inset = (resources.displayMetrics.density * if (resources.configuration.isScreenRound) 32 else 16).toInt()
            setPadding(inset, inset, inset, inset)
        }
        fun button(label: Int, action: () -> Unit) {
            column.addView(Button(this).apply {
                setText(label)
                setOnClickListener { action() }
            })
        }
        if (report != null) button(R.string.crash_copy, ::copyReport)
        button(R.string.crash_close, ::finishAndRemoveTask)
        (report?.text ?: getString(R.string.crash_empty)).lineSequence().chunked(12).forEach { lines ->
            column.addView(TextView(this).apply {
                typeface = Typeface.MONOSPACE
                text = lines.joinToString("\n")
                setTextIsSelectable(true)
            })
        }
        setContentView(ScrollView(this).apply { addView(column) })
    }

    companion object {
        fun open(context: Context, crashed: Boolean = false) {
            context.startActivity(Intent(context, CrashActivity::class.java).apply {
                putExtra("crashed", crashed)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            })
        }

        fun showPending(activity: Activity) {
            // Retry only once if the OS blocked the initial background launch.
            val store = CrashReports(activity)
            if (store.hasPending() && store.markRead()) open(activity, crashed = true)
        }
    }
}
