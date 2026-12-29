package cn.guoyujie666.music.compose.core.player

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.ContextWrapper
import android.content.Intent
import android.os.Looper
import android.provider.Settings
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.SessionResult
import androidx.test.core.app.ApplicationProvider
import cn.guoyujie666.music.compose.core.model.MusicInfo
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowBuild
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@androidx.annotation.OptIn(UnstableApi::class)
class XiaomiBackgroundPlaylistPopupTest {
    private val app: Application get() = ApplicationProvider.getApplicationContext()
    private val manager get() = app.getSystemService(NotificationManager::class.java)
    private val choice = XiaomiBackgroundPlaylistPopup
    private val first = MusicInfo.local("first", "First song", "Artist", filePath = "/first.mp3")
    private val second = MusicInfo.local("second", "Second song", "Artist", filePath = "/second.mp3")

    @Before fun setup() {
        ShadowBuild.setManufacturer("Xiaomi")
        ShadowBuild.setBrand("Redmi")
        choice.setChoice(app, XiaomiBackgroundPlaylistPopup.Choice.UNASKED)
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    }

    @After fun cleanup() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(3))
        manager.cancel(MediaPlaylistPickerAction.PICKER_NOTIFICATION_ID)
        MediaPlaylistPickerAction.takeDeferredPicker()
        choice.setChoice(app, XiaomiBackgroundPlaylistPopup.Choice.UNASKED)
    }

    @Test fun optionalOemGuideRefusalAndReattemptNeverClaimPermissionGranted() {
        assertTrue(choice.isSupportedDevice("Xiaomi", "Redmi"))
        assertTrue(choice.isSupportedDevice("unknown", "POCO"))
        assertFalse(choice.isSupportedDevice("Google", "Pixel"))
        assertTrue(choice.shouldOffer(app))
        assertFalse(choice.mayRequestBackgroundPopup(app))
        choice.setChoice(app, XiaomiBackgroundPlaylistPopup.Choice.DECLINED)
        assertFalse(choice.shouldOffer(app))
        assertFalse(choice.mayRequestBackgroundPopup(app))
        // Permanent settings can explicitly opt in later, regardless of refusal.
        choice.setChoice(app, XiaomiBackgroundPlaylistPopup.Choice.OPTED_IN)
        assertFalse(choice.shouldOffer(app))
        assertTrue(choice.mayRequestBackgroundPopup(app))
        ShadowBuild.setManufacturer("Google")
        ShadowBuild.setBrand("Pixel")
        assertFalse(choice.shouldOffer(app))
        assertFalse(choice.mayRequestBackgroundPopup(app))
    }

    @Test fun permissionGuideUsesDocumentedEditorAndGracefulSystemSettingsFallback() {
        val opened = mutableListOf<Intent>()
        val context = object : ContextWrapper(app) {
            override fun startActivity(intent: Intent) {
                opened += intent
                if (opened.size == 1) throw android.content.ActivityNotFoundException()
            }
        }
        choice.openPermissionEditor(context)
        assertEquals(2, opened.size)
        assertEquals("miui.intent.action.APP_PERM_EDITOR", opened[0].action)
        assertEquals("com.miui.securitycenter", opened[0].`package`)
        assertTrue(opened[0].hasCategory(Intent.CATEGORY_DEFAULT))
        assertEquals(app.packageName, opened[0].getStringExtra("extra_pkgname"))
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, opened[1].action)
        assertEquals("package:${app.packageName}", opened[1].dataString)
    }

    @Test fun consentAndVerifiedSystemCallerAreBothRequired() {
        choice.setChoice(app, XiaomiBackgroundPlaylistPopup.Choice.DECLINED)
        MediaPlaylistPickerAction.requestUserSelection(app, first, systemCaller = true)
        assertNull(shadowOf(app).nextStartedActivity)
        assertNotNull(shadowOf(manager).getNotification(MediaPlaylistPickerAction.PICKER_NOTIFICATION_ID))

        choice.setChoice(app, XiaomiBackgroundPlaylistPopup.Choice.OPTED_IN)
        MediaPlaylistPickerAction.requestUserSelection(app, second, systemCaller = false)
        assertNull(shadowOf(app).nextStartedActivity)
        val fallback = requireNotNull(shadowOf(manager).getNotification(MediaPlaylistPickerAction.PICKER_NOTIFICATION_ID))
        assertEquals(second, MediaPlaylistPickerAction.readSnapshot(shadowOf(fallback.contentIntent).savedIntent))
    }

    @Test fun normalAuthorizedLaunchUsesExactSnapshotAndSuppressesFallbackAfterArrival() {
        choice.setChoice(app, XiaomiBackgroundPlaylistPopup.Choice.OPTED_IN)
        assertEquals(SessionResult.RESULT_SUCCESS,
            MediaPlaylistPickerAction.requestUserSelection(app, first, systemCaller = true).resultCode)
        val launched = requireNotNull(shadowOf(app).nextStartedActivity)
        assertEquals(MediaPlaylistPickerActivity::class.java.name, launched.component?.className)
        assertEquals(first, MediaPlaylistPickerAction.readSnapshot(launched))
        assertTrue(launched.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertNull(MediaPlaylistPickerAction.takeDeferredPicker())
        assertTrue(MediaPlaylistPickerAction.clearDeferredPicker(launched))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        assertNull(shadowOf(manager).getNotification(MediaPlaylistPickerAction.PICKER_NOTIFICATION_ID))
        assertNull(MediaPlaylistPickerAction.takeDeferredPicker())
    }

    @Test fun silentSystemDenialPostsExactFallbackAndRetainsRequestForForeground() {
        choice.setChoice(app, XiaomiBackgroundPlaylistPopup.Choice.OPTED_IN)
        MediaPlaylistPickerAction.requestUserSelection(app, first, systemCaller = true)
        // Robolectric records startActivity but does not actually instantiate
        // the picker, modeling HyperOS's silent background-launch suppression.
        assertNotNull(shadowOf(app).nextStartedActivity)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        val fallback = requireNotNull(shadowOf(manager).getNotification(MediaPlaylistPickerAction.PICKER_NOTIFICATION_ID))
        assertTrue(shadowOf(fallback.contentIntent).isActivity)
        assertEquals(first, MediaPlaylistPickerAction.readSnapshot(shadowOf(fallback.contentIntent).savedIntent))
        assertEquals(first, MediaPlaylistPickerAction.readSnapshot(MediaPlaylistPickerAction.takeDeferredPicker()))
    }

    @Test fun explicitSystemDenialFallsBackImmediatelyAndStaleRequestCannotCancelNewOne() {
        choice.setChoice(app, XiaomiBackgroundPlaylistPopup.Choice.OPTED_IN)
        val denied = object : ContextWrapper(app) {
            override fun startActivity(intent: Intent) { throw SecurityException("System denied") }
        }
        MediaPlaylistPickerAction.requestUserSelection(denied, first, systemCaller = true)
        val old = requireNotNull(shadowOf(manager).getNotification(MediaPlaylistPickerAction.PICKER_NOTIFICATION_ID))
        val oldIntent = shadowOf(old.contentIntent).savedIntent
        MediaPlaylistPickerAction.requestUserSelection(denied, second, systemCaller = true)
        val newer = requireNotNull(shadowOf(manager).getNotification(MediaPlaylistPickerAction.PICKER_NOTIFICATION_ID))
        assertEquals(second, MediaPlaylistPickerAction.readSnapshot(shadowOf(newer.contentIntent).savedIntent))
        assertFalse(MediaPlaylistPickerAction.clearDeferredPicker(oldIntent))
        assertEquals(second, MediaPlaylistPickerAction.readSnapshot(MediaPlaylistPickerAction.takeDeferredPicker()))
    }
}
