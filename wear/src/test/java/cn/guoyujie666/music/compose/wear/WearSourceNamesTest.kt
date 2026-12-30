package cn.guoyujie666.music.compose.wear

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.wear.compose.material3.Text
import cn.guoyujie666.music.compose.core.model.KnownSources
import cn.guoyujie666.music.compose.core.setting.SettingsManager
import cn.guoyujie666.music.compose.wear.download.WearPlaybackCacheManager
import cn.guoyujie666.music.compose.wear.settings.WearSettingsController
import cn.guoyujie666.music.compose.wear.settings.WearSourceSettingsScreen
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "zh-rCN-w192dp-h240dp-notround-xhdpi")
class WearSourceNamesTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun switchPersistsBothValuesInTheExistingSetting() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settings = SettingsManager(context)
        val controller = WearSettingsController(context, settings, WearPlaybackCacheManager(context, settings))
        compose.setContent {
            val state by controller.uiState.collectAsState()
            WearMusicScaffold(isWatch = true, sourceNameType = state.sourceNameType) {
                WearSourceSettingsScreen(
                    activeUserApiName = null,
                    onOpenUserApi = {},
                    onSelectSourceNameType = controller::setSourceNameType,
                )
            }
        }
        val toggle = compose.onNodeWithText("显示真实来源名")
        toggle.assertIsOff().performClick()
        compose.waitUntil { controller.uiState.value.sourceNameType == "real" }
        toggle.assertIsOn()
        assertEquals("real", runBlocking { settings.getSettings().sourceNameType })
        toggle.performClick()
        compose.waitUntil { controller.uiState.value.sourceNameType == "alias" }
        toggle.assertIsOff()
        assertEquals("alias", runBlocking { settings.getSettings().sourceNameType })
    }

    @Test
    fun changingStyleRelabelsOnlyTheSixOnlinePlatforms() {
        val style = mutableStateOf("alias")
        compose.setContent {
            WearMusicScaffold(isWatch = true, sourceNameType = style.value) {
                Column {
                    (KnownSources.all + KnownSources.ALL + "custom").forEach { id ->
                        Text("$id · ${wearSourceName(id)}")
                    }
                }
            }
        }
        val labels = mapOf(
            "kw" to ("小蜗 (kw)" to "酷我音乐"),
            "kg" to ("小枸 (kg)" to "酷狗音乐"),
            "tx" to ("小秋 (tx)" to "企鹅音乐"),
            "wy" to ("小芸 (wy)" to "网易音乐"),
            "mg" to ("小蜜 (mg)" to "咪咕音乐"),
            "sd" to ("小汽 (sd)" to "汽水音乐"),
        )
        for (type in listOf("alias", "real", "alias")) {
            style.value = type
            labels.forEach { (id, names) ->
                val expected = if (type == "real") names.second else names.first
                compose.onNodeWithText("$id · $expected").assertExists()
            }
            compose.onNodeWithText("all · 聚合").assertExists()
            compose.onNodeWithText("local · 本地音乐").assertExists()
            compose.onNodeWithText("custom · 在线来源").assertExists()
        }
    }
}
