package cn.guoyujie666.music.compose.core.userapi

import android.app.Application
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.MusicInfoMetaOnline
import cn.guoyujie666.music.compose.core.model.UserApiInfo
import cn.guoyujie666.music.compose.core.model.UserApiSourceInfo
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@OptIn(ExperimentalCoroutinesApi::class)
class UserApiSourceBridgeCorrelationTest {
    private fun song(source: String) = MusicInfo(
        "id_$source", "Synthetic song", "Synthetic artist", source, "01:00",
        MusicInfoMetaOnline("id_$source", "Synthetic album"),
    )

    @Test fun concurrentResponsesAndCancelledLateCallbacksAreNeverMisattributed() = runTest {
        val keys = mutableListOf<String>()
        val source = UserApiSourceInfo("Synthetic", actions = listOf("musicUrl"), qualitys = listOf("flac"))
        val bridge = UserApiSourceBridge("user_api_test", "Synthetic", source,
            UserApiInfo("test", "Synthetic"), "test") { action, data ->
            assertEquals("request", action)
            keys += JSONObject(data).getString("requestKey")
            true
        }
        fun deliver(key: String, value: String) {
            bridge.onScriptResponse(key,
                """{"requestKey":"$key","status":true,"result":{"data":{"url":"https://audio.test/$value"}}}""")
        }
        val first = async { bridge.getMusicUrl(song("kw"), "flac") }
        val second = async { bridge.getMusicUrl(song("wy"), "flac") }
        runCurrent()
        assertEquals(2, keys.distinct().size)
        deliver(keys[1], "winner")
        deliver("", "no-key")
        runCurrent()
        assertEquals("https://audio.test/winner", second.await().getOrThrow())
        assertFalse(first.isCompleted)
        first.cancelAndJoin()
        val next = async { bridge.getMusicUrl(song("tx"), "flac") }
        runCurrent()
        deliver(keys[0], "cancelled-loser")
        deliver("", "old-no-key")
        runCurrent()
        assertFalse(next.isCompleted)
        deliver(keys[2], "next")
        assertEquals("https://audio.test/next", next.await().getOrThrow())
        bridge.destroy()
    }
}
