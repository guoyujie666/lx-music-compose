package cn.guoyujie666.music.compose.core.player

import android.app.NotificationManager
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!acceptSnapshot(intent)) return
        setContent {
            val mode by settings.appearanceModeFlow.collectAsStateWithLifecycle(initialValue = AppearanceMode.System)
            val colors by settings.themeColorsFlow.collectAsStateWithLifecycle(initialValue = ThemeColorSettings())
            val font by settings.appFontSizeFlow.collectAsStateWithLifecycle(initialValue = AppFontSize.System)
            val scale by settings.appUiScaleFlow.collectAsStateWithLifecycle(initialValue = AppUiScale.DEFAULT)
            LxMusicTheme(
                darkTheme = mode.isDark(isSystemInDarkTheme()),
                colorSettings = colors, appFontSize = font, uiScalePercent = scale,
            ) {
                song?.let { snapshot ->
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

    private fun acceptSnapshot(intent: Intent): Boolean {
        val snapshot = MediaPlaylistPickerAction.readSnapshot(intent)
        if (snapshot == null) {
            finish()
            return false
        }
        if (MediaPlaylistPickerAction.isFallback(intent)) {
            getSystemService(NotificationManager::class.java)
                .cancel(MediaPlaylistPickerAction.PICKER_NOTIFICATION_ID)
        }
        song = snapshot
        return true
    }
}
