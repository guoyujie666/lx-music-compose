package cn.guoyujie666.music.compose.wear

import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class WearActivity : ComponentActivity() {
    private lateinit var player: WearPlayerConnection
    private var library by mutableStateOf<WearLocalLibraryState>(WearLocalLibraryState.PermissionRequired)
    private var libraryLoad: Job? = null
    private val audioPermission = wearAudioReadPermission(Build.VERSION.SDK_INT)
    private val requestAudio = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        refreshLibrary()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        player = WearPlayerConnection(applicationContext)
        setContent {
            val playback by player.state.collectAsStateWithLifecycle()
            WearMusicApp(
                playback = playback,
                onPlaybackAction = player::dispatch,
                localLibrary = library,
                onRefreshLibrary = ::refreshLibrary,
                onRequestLibraryAccess = { requestAudio.launch(audioPermission) },
                onPlayLocalTrack = { index ->
                    val tracks = (library as? WearLocalLibraryState.Loaded)?.tracks.orEmpty()
                    index in tracks.indices && player.playItems(tracks.map(WearLocalTrack::toMediaItem), index)
                },
            )
        }
    }

    override fun onStart() {
        super.onStart()
        player.connect()
        refreshLibrary()
    }

    override fun onStop() {
        libraryLoad?.cancel()
        player.disconnect()
        super.onStop()
    }

    private fun refreshLibrary() {
        libraryLoad?.cancel()
        if (checkSelfPermission(audioPermission) != PackageManager.PERMISSION_GRANTED) {
            library = WearLocalLibraryState.PermissionRequired
            return
        }
        library = WearLocalLibraryState.Loading
        libraryLoad = lifecycleScope.launch {
            library = try {
                WearLocalLibraryState.Loaded(readWearLocalMusic(contentResolver))
            } catch (error: CancellationException) {
                throw error
            } catch (error: SecurityException) {
                WearLocalLibraryState.PermissionRequired
            } catch (error: Exception) {
                Log.w("WearLibrary", "Local music query failed", error)
                WearLocalLibraryState.ReadFailed
            }
        }
    }
}
