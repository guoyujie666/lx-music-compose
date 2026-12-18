package cn.guoyujie666.music.compose.core.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CrashReportsTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun preservesMetadataCausesAndFramesButNotCredentials() {
        val store = CrashReports(temp.newFolder())
        val cause = IllegalArgumentException("token=abc123")
        val error = IllegalStateException("GET https://example.org/?key=secret", cause)
        error.addSuppressed(IllegalAccessException("suppressed"))
        store.record(1000L, "Device: Watch\nSystem: Android 15", Thread.currentThread(), error)
        val report = store.load().single().text
        assertTrue(report.contains("Device: Watch\nSystem: Android 15"))
        assertTrue(report.contains("Thread: ${Thread.currentThread().name}"))
        assertTrue(report.contains("at ${javaClass.name}"))
        assertTrue(report.contains("Caused by: java.lang.IllegalArgumentException"))
        assertTrue(report.contains("Suppressed: java.lang.IllegalAccessException"))
        assertFalse(report.contains("secret"))
        assertFalse(report.contains("abc123"))
    }

    @Test fun boundsHistoryAndSupportsReadAndClearAcrossRestarts() {
        val directory = temp.newFolder()
        val store = CrashReports(directory)
        for (i in 1L..7L) store.record(i, "Build $i", Thread.currentThread(), Error("x".repeat(50000)))
        val reopened = CrashReports(directory)
        assertTrue(reopened.hasPending())
        assertEquals(5, reopened.load().size)
        assertTrue(reopened.load().first().text.contains("Build 7"))
        assertTrue(reopened.load().all { it.text.length <= 33000 })
        reopened.markRead()
        assertFalse(store.hasPending())
        assertTrue(reopened.clear())
        assertTrue(store.load().isEmpty())
    }

    @Test fun alwaysDelegatesEvenIfRecordingFails() {
        val error = Error("original")
        var delegated: Throwable? = null
        val handler = CrashHandler({ _, cause -> delegated = cause }) { _, _ -> error("storage failure") }
        handler.uncaughtException(Thread.currentThread(), error)
        assertSame(error, delegated)
    }
}
