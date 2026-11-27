package cn.guoyujie666.music.compose

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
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
            LxMusicApp(viewModel = viewModel)
        }
    }

    override fun onStart() {
        super.onStart()
        desktopLyrics.setActivityVisible(desktopLyricHost, true)
    }

    override fun onResume() {
        super.onResume()
        desktopLyrics.refreshPermission()
    }

    override fun onStop() {
        desktopLyrics.setActivityVisible(desktopLyricHost, false)
        super.onStop()
    }
}
