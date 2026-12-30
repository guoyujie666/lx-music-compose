package cn.guoyujie666.music.compose

import android.app.Application
import cn.guoyujie666.music.compose.core.player.removeRetiredPlaylistPickerArtifacts
import cn.guoyujie666.music.compose.core.diagnostics.CrashActivity
import cn.guoyujie666.music.compose.core.diagnostics.CrashReports
import cn.guoyujie666.music.compose.ui.diagnostics.showPhoneCrashPage
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class LxApplication : Application(), CrashActivity.Host {
    override fun showCrashPage(activity: CrashActivity) = activity.showPhoneCrashPage()

    override fun onCreate() {
        val viewer = CrashReports.inViewerProcess(this)
        if (!viewer) CrashReports.install(this, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)
        super.onCreate()
        if (!viewer) {
            removeRetiredPlaylistPickerArtifacts(this)
        }
    }
}
