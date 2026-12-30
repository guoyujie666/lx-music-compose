package cn.guoyujie666.music.compose.wear.filepicker

import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WearAllFilesSettingsTest {
    private val packageName = "cn.guoyujie666.music.compose.wear"

    @Test fun perAppPageSucceedsWithoutOpeningGlobal() {
        val attempts = mutableListOf<Intent>()
        assertTrue(tryLaunchWearAllFilesSettings(packageName) { attempts += it })
        assertEquals(1, attempts.size)
        assertEquals(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, attempts.single().action)
        assertEquals("package:$packageName", attempts.single().dataString)
    }

    @Test fun oppoSecurityDenialFallsBackToGlobalPage() {
        val attempts = mutableListOf<Intent>()
        assertTrue(tryLaunchWearAllFilesSettings(packageName) {
            attempts += it
            if (attempts.size == 1) throw SecurityException("not exported from uid 1000")
        })
        assertEquals(listOf(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION), attempts.map { it.action })
        assertNull(attempts.last().data)
    }

    @Test fun missingPerAppPageFallsBackToGlobalPage() {
        var count = 0
        assertTrue(tryLaunchWearAllFilesSettings(packageName) { if (++count == 1) throw ActivityNotFoundException() })
        assertEquals(2, count)
    }

    @Test fun anyCombinationOfUnavailablePagesReturnsFalse() {
        for (firstDenied in listOf(false, true)) {
            for (secondDenied in listOf(false, true)) {
                var count = 0
                assertFalse(tryLaunchWearAllFilesSettings(packageName) {
                    val denied = if (++count == 1) firstDenied else secondDenied
                    if (denied) throw SecurityException("not exported") else throw ActivityNotFoundException()
                })
                assertEquals(2, count)
            }
        }
    }
}
