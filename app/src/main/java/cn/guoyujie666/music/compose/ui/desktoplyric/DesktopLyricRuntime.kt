package cn.guoyujie666.music.compose.ui.desktoplyric

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal enum class DesktopLyricStage(val code: String) {
    PERMISSION("PERMISSION"), WINDOW("WINDOW"), UPDATE("UPDATE")
}

internal sealed interface DesktopLyricStatus {
    data object Inactive : DesktopLyricStatus
    data object Starting : DesktopLyricStatus
    data object Drawn : DesktopLyricStatus
    data object NotDrawn : DesktopLyricStatus
    data class Failed(val stage: DesktopLyricStage, val exception: String? = null) : DesktopLyricStatus
}

/** Kept in-process; the settings page observes actual window events rather than the saved toggle. */
internal object DesktopLyricRuntime {
    private val status = MutableStateFlow<DesktopLyricStatus>(DesktopLyricStatus.Inactive)
    val states = status.asStateFlow()

    fun report(next: DesktopLyricStatus) { status.value = next }

    fun startIfIdle() {
        if (status.value !in listOf(DesktopLyricStatus.Starting, DesktopLyricStatus.Drawn, DesktopLyricStatus.NotDrawn)) {
            report(DesktopLyricStatus.Starting)
        }
    }

    fun frame(drawn: Boolean) {
        if (status.value is DesktopLyricStatus.Failed || status.value == DesktopLyricStatus.Inactive) return
        if (drawn) report(DesktopLyricStatus.Drawn)
        else if (status.value == DesktopLyricStatus.Drawn) report(DesktopLyricStatus.NotDrawn)
    }

    fun frameTimedOut() {
        if (status.value == DesktopLyricStatus.Starting) report(DesktopLyricStatus.NotDrawn)
    }
}
