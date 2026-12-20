package cn.guoyujie666.music.compose.wear

import android.app.Application
import cn.guoyujie666.music.compose.core.diagnostics.CrashActivity
import cn.guoyujie666.music.compose.core.diagnostics.CrashReports
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class WearApplication : Application(), CrashActivity.Host {
    override fun showCrashPage(activity: CrashActivity) = activity.showWearCrashPage()

    override fun onCreate() {
        if (!CrashReports.inViewerProcess(this)) {
            CrashReports.install(this, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)
        }
        super.onCreate()
    }
}
