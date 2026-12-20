package cn.guoyujie666.music.compose.wear

import android.app.Application
import android.content.ClipboardManager
import android.content.Intent
import android.os.Looper
import android.view.View
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.guoyujie666.music.compose.core.diagnostics.CrashActivity
import cn.guoyujie666.music.compose.core.diagnostics.CrashReports
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "zh-rCN-w227dp-h227dp-round-xhdpi")
class CrashActivityTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun roundScreenCopiesTestCrash() = exerciseViewer(simulateBlockedLaunch = false)

    @Test
    @Config(qualifiers = "zh-rCN-w192dp-h240dp-notround-xhdpi")
    fun squareScreenReopensUnreadCrash() = exerciseViewer(simulateBlockedLaunch = true)

    @Test
    @Config(qualifiers = "zh-rCN-w192dp-h192dp-round-xhdpi")
    fun smallWatchCanExpandDeviceAndStack() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val log = File(app.noBackupFilesDir, "crashes/123.log")
        log.parentFile!!.mkdirs()
        log.writeText("time\nDevice: Watch\n\njava.lang.NoSuchMethodError: test\n    at example.read(Source.kt:42)")
        val controller = Robolectric.buildActivity(CrashActivity::class.java).setup()
        val list = compose.onNode(hasScrollToIndexAction())
        compose.onNodeWithText("复制全部信息").assertIsDisplayed()
        list.performScrollToNode(hasText("设备与系统"))
        compose.onNodeWithText("设备与系统").performClick()
        list.performScrollToNode(hasText("Watch"))
        compose.onNodeWithText("Watch").assertIsDisplayed()
        list.performScrollToNode(hasText("异常堆栈"))
        compose.onNodeWithText("异常堆栈").performClick()
        list.performScrollToNode(hasText("Source.kt:42"))
        compose.onNodeWithText("Source.kt:42").assertIsDisplayed()
        controller.pause().stop().destroy()
    }

    @Test fun failedViewerStartupLeavesAPlainTextCopyAction() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val marker = File(app.noBackupFilesDir, "crash-viewer-starting")
        marker.createNewFile()
        val log = File(app.noBackupFilesDir, "crashes/123.log")
        log.parentFile!!.mkdirs()
        log.writeText("time\nDevice: Watch\n\njava.lang.RuntimeException: test")
        val controller = Robolectric.buildActivity(CrashActivity::class.java).setup()
        val activity = controller.get()
        val matches = arrayListOf<View>()
        activity.window.decorView.findViewsWithText(matches, "复制全部信息", View.FIND_VIEWS_WITH_TEXT)
        matches.single().performClick()
        val clip = activity.getSystemService(ClipboardManager::class.java).primaryClip!!
        assertEquals(log.readText(), clip.getItemAt(0).text.toString())
        activity.onWindowFocusChanged(true)
        assertTrue(!marker.exists())
        controller.pause().stop().destroy()
    }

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
        compose.onNodeWithText("复制全部信息").performClick()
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
