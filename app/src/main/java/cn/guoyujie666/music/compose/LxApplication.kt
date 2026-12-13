package cn.guoyujie666.music.compose

import android.app.Application
import cn.guoyujie666.music.compose.wearsync.PhoneWearSyncManager
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class LxApplication : Application() {
    @Inject lateinit var wearSync: PhoneWearSyncManager

    override fun onCreate() {
        super.onCreate()
        wearSync.startDataLayer()
    }
}
