package cn.guoyujie666.music.compose.ui.desktoplyric

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class DesktopLyricRuntimeTest {
    private val runtime = DesktopLyricRuntime

    @Before @After fun reset() = runtime.report(DesktopLyricStatus.Inactive)

    @Test fun enablingTheWindowIsNotTheSameAsDrawingIt() {
        runtime.startIfIdle()
        assertEquals(DesktopLyricStatus.Starting, runtime.states.value)
        runtime.frame(false)
        assertEquals(DesktopLyricStatus.Starting, runtime.states.value)
        runtime.frame(true)
        assertEquals(DesktopLyricStatus.Drawn, runtime.states.value)
    }

    @Test fun windowWithoutAFrameAndLaterRecoveryAreReported() {
        runtime.startIfIdle()
        runtime.frameTimedOut()
        assertEquals(DesktopLyricStatus.NotDrawn, runtime.states.value)
        runtime.frame(true)
        assertEquals(DesktopLyricStatus.Drawn, runtime.states.value)
        runtime.frame(false)
        assertEquals(DesktopLyricStatus.NotDrawn, runtime.states.value)
    }

    @Test fun errorStageIsNotOverwrittenByALateDrawOrTimeout() {
        runtime.startIfIdle()
        val failure = DesktopLyricStatus.Failed(DesktopLyricStage.WINDOW, "BadTokenException")
        runtime.report(failure)
        runtime.frame(true)
        runtime.frameTimedOut()
        assertEquals(failure, runtime.states.value)
        runtime.startIfIdle()
        assertEquals(DesktopLyricStatus.Starting, runtime.states.value)
    }

    @Test fun resumeAndDrawTimeoutDoNotDowngradeADrawnWindow() {
        runtime.startIfIdle()
        runtime.frame(true)
        runtime.startIfIdle()
        runtime.frameTimedOut()
        assertEquals(DesktopLyricStatus.Drawn, runtime.states.value)
    }
}
