package cn.guoyujie666.music.compose.ui.home

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalConfiguration
import android.content.res.Configuration
import cn.guoyujie666.music.compose.ui.theme.rememberWindowLayoutInfo
import cn.guoyujie666.music.compose.ui.theme.WindowLayoutType
import androidx.test.core.app.ApplicationProvider
import cn.guoyujie666.music.compose.core.model.AppFontSize
import cn.guoyujie666.music.compose.core.setting.SettingsManager
import cn.guoyujie666.music.compose.ui.common.SettingsBottomSheet
import cn.guoyujie666.music.compose.ui.common.SettingsGroup
import cn.guoyujie666.music.compose.ui.common.TouchMenuPositionProvider
import cn.guoyujie666.music.compose.ui.i18n.Strings
import cn.guoyujie666.music.compose.ui.theme.AppDropdownMenuPopup
import cn.guoyujie666.music.compose.ui.home.tabs.AppAppearanceSizeSettings
import cn.guoyujie666.music.compose.ui.theme.AppAlertDialog
import cn.guoyujie666.music.compose.ui.theme.LxMusicTheme
import cn.guoyujie666.music.compose.ui.theme.WithSystemTextDensity
import cn.guoyujie666.music.compose.ui.theme.scaledSystemDensity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import android.app.Application

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w360dp-h800dp-port-mdpi", application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AppAppearanceScaleUiTest {
    @get:Rule val ui = createComposeRule()

    @Test fun scaleAndFontRemainIndependentAndSliderCommitsIntegerValue() {
        val percent = mutableStateOf(100)
        val font = mutableStateOf(AppFontSize.Normal)
        ui.setContent {
            LxMusicTheme(darkTheme = false, appFontSize = font.value, uiScalePercent = percent.value) {
                Column {
                    Text("Scale", Modifier.testTag("bodyText"), fontSize = 20.sp)
                    Box(Modifier.size(48.dp).testTag("box"))
                    WithSystemTextDensity { Text("Lyrics", Modifier.testTag("lyrics"), fontSize = 20.sp) }
                    AppAppearanceSizeSettings(font.value, percent.value, { font.value = it }, { percent.value = it })
                }
            }
        }
        fun width(tag: String) = ui.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot.width
        val initialBox = width("box")
        val initialText = width("bodyText")
        val initialLyrics = width("lyrics")
        val slider = ui.onNodeWithContentDescription(Strings.get("app_ui_scale"))
        slider.performSemanticsAction(SemanticsActions.SetProgress) { it(117f) }
        ui.runOnIdle { assertEquals(117, percent.value) }
        assertEquals(initialBox * 1.17f, width("box"), 1.5f)
        assertTrue(width("bodyText") > initialText * 1.10f)
        assertTrue(width("lyrics") > initialLyrics * 1.10f)
        val scaledLyrics = width("lyrics")
        val scaledBox = width("box")
        val scaledText = width("bodyText")
        ui.runOnIdle { font.value = AppFontSize.ExtraLarge }
        assertEquals(scaledBox, width("box"), 0.1f)
        assertEquals(scaledLyrics, width("lyrics"), 0.1f)
        assertTrue(width("bodyText") > scaledText * 1.08f)
        slider.performSemanticsAction(SemanticsActions.SetProgress) { it(80f) }
        ui.runOnIdle { assertEquals(80, percent.value) }
        assertEquals(initialBox * .8f, width("box"), 1.5f)
        slider.performSemanticsAction(SemanticsActions.SetProgress) { it(120f) }
        ui.runOnIdle { assertEquals(120, percent.value) }
        assertEquals(initialBox * 1.2f, width("box"), 1.5f)
    }

    @Test fun actualSettingsSheetDialogAndPopupInheritScaleAndTextSize() {
        val probeStyle = TextStyle(fontSize = 20.sp, fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.Normal, letterSpacing = 0.sp)
        val mode = mutableStateOf("home")
        val scale = mutableStateOf(120)
        val size = mutableStateOf(AppFontSize.ExtraLarge)
        ui.setContent {
            LxMusicTheme(false, appFontSize = size.value, uiScalePercent = scale.value) {
                Column {
                    Text("Probe", Modifier.testTag("bodyText"), style = probeStyle)
                    Box(Modifier.size(40.dp).testTag("bodyBox"))
                    if (mode.value == "sheet") {
                        SettingsBottomSheet("Player settings", onDismiss = { mode.value = "home" }) {
                            Text("Probe", Modifier.testTag("floatText"), style = probeStyle)
                            Box(Modifier.size(40.dp).testTag("floatBox"))
                            TextButton(onClick = { mode.value = "home" }) { Text("Dismiss sheet") }
                        }
                    }
                    if (mode.value == "dialog") {
                        AppAlertDialog(onDismissRequest = { mode.value = "home" }, title = {
                            Text("Probe", Modifier.testTag("floatText"), style = probeStyle)
                        }, text = {
                            Box(Modifier.size(40.dp).testTag("floatBox"))
                        }, confirmButton = { TextButton(onClick = { mode.value = "home" }) { Text("Dismiss dialog") } })
                    }
                    if (mode.value == "popup") {
                        AppDropdownMenuPopup(expanded = true, onDismissRequest = { mode.value = "home" },
                            popupPositionProvider = remember { TouchMenuPositionProvider(null, 0) }) {
                            Text("Probe", Modifier.testTag("floatText"), style = probeStyle)
                            Box(Modifier.size(40.dp).testTag("floatBox"))
                            TextButton(onClick = { mode.value = "home" }) { Text("Dismiss popup") }
                        }
                    }
                    SettingsGroup { choice("Popup choice", listOf(1 to "Probe", 2 to "Second"), 1) {} }
                    if (mode.value == "home") TextButton(onClick = { mode.value = "sheet" }) { Text("Open sheet") }
                }
            }
        }
        fun width(tag: String) = ui.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.width
        ui.runOnIdle { scale.value = 80; size.value = AppFontSize.Normal }
        val smallText = width("bodyText")
        val smallBox = width("bodyBox")
        ui.runOnIdle { scale.value = 120; size.value = AppFontSize.ExtraLarge }
        val parentText = width("bodyText")
        val parentBox = width("bodyBox")
        for (form in listOf("sheet", "dialog", "popup")) {
            ui.runOnIdle { mode.value = form }
            assertEquals("$form text scale", parentText, width("floatText"), 1f)
            assertEquals("$form dp scale", parentBox, width("floatBox"), 1f)
            // Also change settings while an independent window is open.
            ui.runOnIdle { scale.value = 80; size.value = AppFontSize.Normal }
            assertEquals(smallText, width("floatText"), 1f)
            assertEquals(smallBox, width("floatBox"), 1f)
            ui.onNodeWithText("Dismiss $form").performClick()
            ui.onNodeWithTag("floatBox").assertDoesNotExist()
            ui.runOnIdle { scale.value = 120; size.value = AppFontSize.ExtraLarge }
        }
        ui.onNodeWithText("Popup choice").performClick()
        ui.onNodeWithText("Second").assertIsDisplayed()
        ui.onNodeWithText("Second").performClick()
        ui.onNodeWithText("Second").assertDoesNotExist()
    }

    @Test fun systemFontScalingRetainsConversionAndDefaultDensity() {
        val native = Density(2f, 1.8f)
        val scaled = scaledSystemDensity(native, 115)
        assertSame(native, scaledSystemDensity(native, 100))
        assertEquals(2.3f, scaled.density, .001f)
        assertEquals(with(native) { 20.sp.toDp().value }, with(scaled) { 20.sp.toDp().value }, .001f)
        assertEquals(40f, with(native) { 20.dp.toPx() }, .001f)
        assertEquals(46f, with(scaled) { 20.dp.toPx() }, .001f)
    }

    @Test fun physicalSafeInsetsStayFixedAndResponsiveBreakpointsUseLogicalDp() {
        val scale = mutableStateOf(100)
        var layout = WindowLayoutType.COMPACT
        ui.setContent {
            val systemConfig = LocalConfiguration.current
            val config = remember(systemConfig) {
                Configuration(systemConfig).apply {
                    screenWidthDp = 650
                    screenHeightDp = 360
                }
            }
            CompositionLocalProvider(LocalConfiguration provides config) {
                LxMusicTheme(false, uiScalePercent = scale.value) {
                    val type = rememberWindowLayoutInfo()
                    SideEffect { layout = type.type; check(type.isLandscape) }
                    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets(left = 21, top = 37))) {
                        Box(Modifier.size(40.dp).testTag("safeChild"))
                    }
                }
            }
        }
        fun bounds() = ui.onNodeWithTag("safeChild").fetchSemanticsNode().boundsInRoot
        val original = bounds()
        ui.runOnIdle { assertEquals(WindowLayoutType.MEDIUM, layout); scale.value = 120 }
        val increased = bounds()
        assertEquals(original.left, increased.left, .1f)
        assertEquals(original.top, increased.top, .1f)
        assertEquals(original.width * 1.2f, increased.width, 1.5f)
        ui.runOnIdle { assertEquals(WindowLayoutType.COMPACT, layout); scale.value = 80 }
        val decreased = bounds()
        assertEquals(original.left, decreased.left, .1f)
        assertEquals(original.top, decreased.top, .1f)
        assertEquals(original.width * .8f, decreased.width, 1.5f)
    }

    @Test fun persistenceAndRestoreDoNotOverwriteFontPreference() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = SettingsManager(context)
        val original = manager.getSettings()
        try {
            manager.updateAppFontSize(AppFontSize.Large)
            manager.updateAppUiScale(117)
            val restored = SettingsManager(context).getSettings()
            assertEquals(117, restored.appUiScalePercent)
            assertEquals(AppFontSize.Large, restored.appFontSize)
            manager.restoreSettings(restored.copy(appUiScalePercent = Int.MAX_VALUE, appFontSize = AppFontSize.Normal))
            assertEquals(120, manager.getSettings().appUiScalePercent)
            assertEquals(AppFontSize.Normal, manager.getSettings().appFontSize)
        } finally { manager.restoreSettings(original) }
    }
}
