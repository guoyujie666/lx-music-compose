package cn.guoyujie666.music.compose.core.player

import android.app.Activity
import android.app.NotificationManager
import android.app.KeyguardManager
import android.os.Build
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.WindowManager
import cn.guoyujie666.music.compose.R
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.guoyujie666.music.compose.core.model.AppFontSize
import cn.guoyujie666.music.compose.core.model.AppUiScale
import cn.guoyujie666.music.compose.core.model.AppearanceMode
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.ThemeColorSettings
import cn.guoyujie666.music.compose.core.setting.SettingsManager
import cn.guoyujie666.music.compose.ui.home.viewmodel.PlayerViewModel
import cn.guoyujie666.music.compose.ui.playdetail.NowPlayingPlaylistDialog
import cn.guoyujie666.music.compose.ui.theme.LxMusicTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/** Only the immutable PendingIntents in MediaPlaylistPickerAction can open this
 * non-exported activity. No song IDs/URLs are accepted through MainActivity. */
@AndroidEntryPoint
class MediaPlaylistPickerActivity : ComponentActivity() {
    private val player: PlayerViewModel by viewModels()
    @Inject lateinit var settings: SettingsManager
    private var song by mutableStateOf<MusicInfo?>(null)
    private var unlocked by mutableStateOf(false)
    private var unlocking = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!acceptSnapshot(intent)) return
        // If the platform has not already dismissed the keyguard, the opaque,
        // secure blank window must become eligible for onResume before asking
        // the system to authenticate. Do this before any picker content exists.
        if (!isPickerUnlocked()) {
            preparePickerForKeyguard()
        }
        setContent {
            val mode by settings.appearanceModeFlow.collectAsStateWithLifecycle(initialValue = AppearanceMode.System)
            val colors by settings.themeColorsFlow.collectAsStateWithLifecycle(initialValue = ThemeColorSettings())
            val font by settings.appFontSizeFlow.collectAsStateWithLifecycle(initialValue = AppFontSize.System)
            val scale by settings.appUiScaleFlow.collectAsStateWithLifecycle(initialValue = AppUiScale.DEFAULT)
            LxMusicTheme(
                darkTheme = mode.isDark(isSystemInDarkTheme()),
                colorSettings = colors, appFontSize = font, uiScalePercent = scale,
            ) {
                song?.takeIf { unlocked }?.let { snapshot ->
                    // Rotation or switching songs does not change the requested
                    // MusicInfo: selecting a playlist always saves the snapshot.
                    key(snapshot) {
                        NowPlayingPlaylistDialog(song = snapshot, player = player, onDismiss = ::finish)
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        acceptSnapshot(intent)
    }

    override fun onResume() {
        super.onResume()
        checkUnlock()
    }

    override fun onPause() {
        // Hide all private playlist contents before the next entry/resume.
        unlocked = false
        super.onPause()
    }

    private fun checkUnlock() {
        val keyguard = getSystemService(KeyguardManager::class.java)
        if (restorePickerWindowAfterUnlock()) {
            unlocked = true
            return
        }
        unlocked = false
        if (unlocking || Build.VERSION.SDK_INT < 27) return
        // No personal data is composed while the keyguard is present. This is
        // an Activity started by a user-tapped immutable PendingIntent, not a
        // service trampoline. Android owns authentication and can decline it.
        unlocking = true
        preparePickerForKeyguard()
        keyguard.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() {
                unlocking = false
                // Success callback alone isn't enough: require keyguard state
                // to report unlocked before exposing any personal content.
                if (!isFinishing) unlocked = restorePickerWindowAfterUnlock()
            }
            override fun onDismissCancelled() { finish() }
            override fun onDismissError() { finish() }
        })
    }

    private fun acceptSnapshot(intent: Intent): Boolean {
        val snapshot = MediaPlaylistPickerAction.readSnapshot(intent)
        if (snapshot == null) {
            finish()
            return false
        }
        MediaPlaylistPickerAction.clearDeferredPicker(intent)
        if (MediaPlaylistPickerAction.isFallback(intent)) {
            getSystemService(NotificationManager::class.java)
                .cancel(MediaPlaylistPickerAction.PICKER_NOTIFICATION_ID)
        }
        song = snapshot
        return true
    }
}


/** The launch theme is opaque too; there is no transient transparent frame or
 * prior Activity visible behind the authentication gate. */
internal fun Activity.preparePickerForKeyguard() {
    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    window.setBackgroundDrawable(ColorDrawable(Color.BLACK))
    if (Build.VERSION.SDK_INT >= 27) setShowWhenLocked(true)
}

internal fun Activity.isPickerUnlocked(): Boolean {
    val keyguard = getSystemService(KeyguardManager::class.java)
    return !keyguard.isKeyguardLocked && !keyguard.isDeviceLocked
}

/** A keyguard callback is not itself authority to reveal playlist contents. */
internal fun Activity.restorePickerWindowAfterUnlock(): Boolean {
    if (!isPickerUnlocked()) return false
    if (Build.VERSION.SDK_INT >= 27) setShowWhenLocked(false)
    window.setBackgroundDrawableResource(R.color.launch_surface)
    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    return true
}
