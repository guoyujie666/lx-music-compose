package cn.guoyujie666.music.compose.core.diagnostics

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import cn.guoyujie666.music.compose.core.R

/**
 * Runs in :crash. Keep the viewer independent of the player, Compose, DI and the dying process.
 * Read bounded private reports from disk rather than passing stack traces through Binder.
 */
class CrashActivity : Activity() {
    private val store by lazy { CrashReports(this) }
    private val compact by lazy { resources.configuration.screenWidthDp < 300 }
    private var reports = emptyList<CrashReport>()
    private var selected = 0
    private var justCrashed = false
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        justCrashed = savedInstanceState?.getBoolean("crashed")
            ?: (intent.getBooleanExtra("crashed", false) || store.hasPending())
        reports = store.load()
        selected = savedInstanceState?.getInt("index")?.takeIf { it in reports.indices } ?: 0
        render()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("index", selected)
        outState.putBoolean("crashed", justCrashed)
        super.onSaveInstanceState(outState)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && justCrashed) store.markRead()
    }

    private fun render() {
        val round = resources.configuration.isScreenRound
        val horizontal = dp(if (compact) 10 else 20)
        val vertical = dp(if (round) 40 else 20)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(horizontal, vertical, horizontal, vertical)
        }
        val scroll = ScrollView(this).apply {
            isFocusableInTouchMode = true
            setBackgroundColor(0xff101318.toInt())
            isFillViewport = true
            addView(column, MATCH_PARENT, WRAP_CONTENT)
            setOnApplyWindowInsetsListener { view, insets ->
                @Suppress("DEPRECATION")
                view.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
                insets
            }
        }
        setContentView(scroll)

        fun label(value: String, title: Boolean = false) {
            column.addView(TextView(this).apply {
                text = value
                textSize = if (title) (if (compact) 17f else 24f) else (if (compact) 12f else 14f)
                setTextColor(if (title) 0xffe4e8f2.toInt() else 0xffbac4d5.toInt())
                if (title) setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(0, dp(4), 0, dp(8))
            }, MATCH_PARENT, WRAP_CONTENT)
        }

        fun action(value: String, primary: Boolean = false, click: () -> Unit) {
            column.addView(Button(this).apply {
                text = value
                isAllCaps = false
                textSize = if (compact) 13f else 15f
                minHeight = dp(48)
                setPadding(dp(10), dp(6), dp(10), dp(6))
                background = GradientDrawable().apply {
                    cornerRadius = dp(24).toFloat()
                    setColor(if (primary) 0xffabc7ff.toInt() else 0xff272f3a.toInt())
                }
                setTextColor(if (primary) 0xff052f60.toInt() else 0xffdae5f8.toInt())
                setOnClickListener { click() }
            }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(6) })
        }

        val report = reports.getOrNull(selected)
        label(getString(if (justCrashed) R.string.crash_stopped else R.string.crash_title), title = true)
        if (report == null) {
            label(getString(R.string.crash_empty))
        } else {
            if (!compact) label(report.time)
            action(getString(R.string.crash_copy), primary = true) {
                val copied = report.copyToClipboard(this)
                Toast.makeText(this, if (copied) R.string.crash_copied else R.string.crash_copy_failed, Toast.LENGTH_SHORT).show()
            }
        }
        action(getString(R.string.crash_close)) { finishAndRemoveTask() }
        if (report == null) return
        if (reports.size > 1) {
            action(getString(R.string.crash_next, selected + 1, reports.size)) {
                selected = (selected + 1) % reports.size
                justCrashed = false
                render()
            }
        }
        if (compact) label(report.time)
        label(getString(R.string.crash_privacy))
        action(getString(R.string.crash_clear)) {
            AlertDialog.Builder(this)
                .setMessage(R.string.crash_confirm)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.crash_clear) { _, _ ->
                    if (!store.clear()) Toast.makeText(this, R.string.crash_clear_failed, Toast.LENGTH_SHORT).show()
                    reports = store.load()
                    selected = 0
                    justCrashed = false
                    render()
                }.show()
        }
        // Limit each layout's height even for very long exceptions on a small, round display.
        report.text.lineSequence().chunked(12).forEach { lines ->
            column.addView(TextView(this).apply {
                typeface = Typeface.MONOSPACE
                textSize = if (compact) 11f else 13f
                setTextColor(0xffe1e6ef.toInt())
                setBackgroundColor(0xff1b212b.toInt())
                setPadding(dp(8), 0, dp(8), 0)
                text = lines.joinToString("\n")
                setTextIsSelectable(true)
            }, MATCH_PARENT, WRAP_CONTENT)
        }
        if (compact) scroll.requestFocus()
    }

    companion object {
        fun open(context: Context, crashed: Boolean = false) {
            context.startActivity(Intent(context, CrashActivity::class.java).apply {
                putExtra("crashed", crashed)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            })
        }

        fun showPending(activity: Activity) {
            // Retry only once if the OS blocked the initial background launch. A broken
            // viewer must not trap the main app in a restart loop.
            val store = CrashReports(activity)
            if (store.hasPending() && store.markRead()) open(activity, crashed = true)
        }
    }
}
