package cn.guoyujie666.music.compose.wear

import android.app.Application
import android.content.ClipboardManager
import android.content.Intent
import android.os.Looper
import android.view.View
import android.widget.Button
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.guoyujie666.music.compose.core.diagnostics.CrashActivity
import cn.guoyujie666.music.compose.core.diagnostics.CrashReports
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "zh-rCN-w227dp-h227dp-round-xhdpi")
class CrashActivityTest {
    @Test fun roundScreenCopiesTestCrash() = exerciseViewer(simulateBlockedLaunch = false)

    @Test
    @Config(qualifiers = "zh-rCN-w393dp-h851dp-notround-xxhdpi")
    fun phoneLayoutReopensUnreadCrash() = exerciseViewer(simulateBlockedLaunch = true)

    private fun exerciseViewer(simulateBlockedLaunch: Boolean) {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        // Capture the exception before Android can terminate the test process.
        val error = runCatching {
            CrashReports.triggerTestCrash()
            shadowOf(Looper.getMainLooper()).idle()
        }.exceptionOrNull() ?: error("Test crash did not fire")
        assertTrue(error.message.orEmpty().contains("intentional crash test"))
        var delegated: Throwable? = null
        try {
            Thread.setDefaultUncaughtExceptionHandler { _, cause -> delegated = cause }
            CrashReports.install(app, "1.2.3", 456)
            Thread.getDefaultUncaughtExceptionHandler()!!.uncaughtException(Thread.currentThread(), error)
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(previous)
        }
        assertSame(error, delegated)
        var intent = shadowOf(app).nextStartedActivity
        if (simulateBlockedLaunch) {
            val host = Robolectric.buildActivity(android.app.Activity::class.java).setup()
            CrashActivity.showPending(host.get())
            intent = shadowOf(app).nextStartedActivity
            host.pause().stop().destroy()
        }
        assertEquals(CrashActivity::class.java.name, intent.component?.className)
        assertTrue(intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        val controller = Robolectric.buildActivity(CrashActivity::class.java, intent).setup()
        val activity = controller.get()
        val buttons = arrayListOf<View>()
        activity.window.decorView.findViewsWithText(buttons, "复制全部信息", View.FIND_VIEWS_WITH_TEXT)
        (buttons.single() as Button).performClick()
        val report = activity.getSystemService(ClipboardManager::class.java).primaryClip!!
            .getItemAt(0).text.toString()
        for (value in listOf("Device:", "System: Android", "1.2.3 (456)", "Thread:", "intentional crash test", "CrashReports")) {
            assertTrue(value, report.contains(value))
        }
        activity.onWindowFocusChanged(true)
        CrashActivity.showPending(activity)
        assertNull(shadowOf(app).nextStartedActivity)
        controller.pause().stop().destroy()
    }
}
