package cn.guoyujie666.music.compose

import android.os.Bundle
import cn.guoyujie666.music.compose.core.player.isPickerUnlocked
import cn.guoyujie666.music.compose.core.player.MediaPlaylistPickerAction
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import cn.guoyujie666.music.compose.core.diagnostics.CrashActivity
import cn.guoyujie666.music.compose.ui.desktoplyric.DesktopLyricOverlay
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()
    @Inject lateinit var desktopLyrics: DesktopLyricOverlay
    private val desktopLyricHost = Any()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            LxMusicApp(viewModel = viewModel, onDarkThemeChanged = ::updateSystemBarAppearance)
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                MediaPlaylistPickerAction.deferredPickerRequests.collect {
                    // An already visible app can respond immediately. On a
                    // normal media-card/app launch, the StateFlow replay also
                    // fulfills a recent pending request. Never start behind
                    // keyguard or from a background activity/service.
                    openPendingMediaPickerIfVisible()
                }
            }
        }
    }

    private fun updateSystemBarAppearance(darkTheme: Boolean) {
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !darkTheme
            isAppearanceLightNavigationBars = !darkTheme
        }
    }

    override fun onStart() {
        super.onStart()
        viewModel.onForeground()
        desktopLyrics.setActivityVisible(desktopLyricHost, true)
    }

    override fun onResume() {
        super.onResume()
        CrashActivity.showPending(this)
        desktopLyrics.refreshPermission()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) openPendingMediaPickerIfVisible()
    }

    private fun openPendingMediaPickerIfVisible() {
        // The notification shade can temporarily leave an Activity RESUMED
        // without a focused window. Preserve the request until focus returns.
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
            hasWindowFocus() && isPickerUnlocked()
        ) {
            MediaPlaylistPickerAction.takeDeferredPicker()?.let(::startActivity)
        }
    }

    override fun onStop() {
        desktopLyrics.setActivityVisible(desktopLyricHost, false)
        super.onStop()
    }
}
