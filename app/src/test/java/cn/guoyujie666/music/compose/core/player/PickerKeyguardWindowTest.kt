package cn.guoyujie666.music.compose.core.player

import android.app.Activity
import android.app.Application
import android.app.KeyguardManager
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.WindowManager
import cn.guoyujie666.music.compose.R
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class PickerKeyguardWindowTest {
    @Test fun pickerLaunchThemeAndAuthenticationWindowStayOpaqueUntilSystemUnlock() {
        // Exercise the same Android Window and keyguard gate used by the
        // Hilt-backed picker, without requiring playback/storage injection.
        val controller = Robolectric.buildActivity(Activity::class.java)
        val activity = controller.get()
        activity.setTheme(R.style.Theme_LxMusic_PlaylistPicker)
        controller.setup()
        try {
            val theme = activity.obtainStyledAttributes(intArrayOf(android.R.attr.windowIsTranslucent))
            try {
                assertFalse(theme.getBoolean(0, true))
            } finally {
                theme.recycle()
            }
            val keyguard = shadowOf(activity.getSystemService(KeyguardManager::class.java))
            keyguard.setKeyguardLocked(true)
            keyguard.setIsDeviceLocked(true)
            activity.preparePickerForKeyguard()
            assertTrue(activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
            assertEquals(Color.BLACK, (shadowOf(activity.window).backgroundDrawable as ColorDrawable).color)
            assertTrue(shadowOf(activity).getShowWhenLocked())
            assertFalse(activity.restorePickerWindowAfterUnlock())

            // A keyguard transition may first report one of these two states.
            keyguard.setKeyguardLocked(false)
            assertFalse(activity.restorePickerWindowAfterUnlock())
            assertTrue(activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
            keyguard.setIsDeviceLocked(false)
            assertTrue(activity.restorePickerWindowAfterUnlock())
            assertFalse(shadowOf(activity).getShowWhenLocked())
            assertEquals(0, activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE)
        } finally {
            controller.pause().stop().destroy()
        }
    }
}
