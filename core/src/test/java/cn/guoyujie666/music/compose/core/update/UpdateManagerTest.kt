package cn.guoyujie666.music.compose.core.update

import android.content.SharedPreferences
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateManagerTest {
    private val data = mutableMapOf<String, Any>()
    private val editor = mockk<SharedPreferences.Editor>().also { editor ->
        every { editor.putBoolean(any(), any()) } answers { data[firstArg()] = secondArg<Boolean>(); editor }
        every { editor.putLong(any(), any()) } answers { data[firstArg()] = secondArg<Long>(); editor }
        every { editor.apply() } returns Unit
    }
    private val prefs = mockk<SharedPreferences>().also { prefs ->
        every { prefs.edit() } returns editor
        every { prefs.getBoolean(any(), any()) } answers { data[firstArg()] as? Boolean ?: secondArg() }
        every { prefs.getLong(any(), any()) } answers { data[firstArg()] as? Long ?: secondArg() }
    }
    private val release = ReleaseUpdate.Available("3", "notes", "https://example.org", 13)

    @Test fun foregroundDeduplicatesAndOnlyAnnouncesNewVersions() = runTest {
        var calls = 0
        fun manager() = UpdateManager(prefs) { target, code, proxy, channel ->
            assertEquals(UpdateChannel.Stable, channel)
            assertEquals(ReleaseTarget.Phone, target)
            assertEquals(12L, code)
            assertFalse(proxy)
            calls++
            release
        }
        val updates = manager()
        assertTrue(updates.enabled.value)
        repeat(2) { updates.onForeground(this, ReleaseTarget.Phone, 12) }
        testScheduler.advanceUntilIdle()
        assertEquals(release, updates.available.value)
        updates.dismiss()
        assertNull(updates.available.value)
        manager().onForeground(this, ReleaseTarget.Phone, 12)
        testScheduler.advanceUntilIdle()
        assertEquals(1, calls)
    }

    @Test fun disablingCancelsRequestAndPersistsWithoutBlockingManualCheck() = runTest {
        val pending = CompletableDeferred<ReleaseUpdate>()
        val updates = UpdateManager(prefs) { _, _, _, _ -> pending.await() }
        updates.onForeground(this, ReleaseTarget.Wear, 2)
        testScheduler.runCurrent()
        updates.setEnabled(false)
        pending.complete(release)
        testScheduler.advanceUntilIdle()
        assertNull(updates.available.value)
        val next = UpdateManager(prefs) { _, _, proxy, _ -> assertTrue(proxy); release }
        assertFalse(next.enabled.value)
        next.onForeground(this, ReleaseTarget.Wear, 2)
        testScheduler.advanceUntilIdle()
        assertEquals(release, next.checkManually(ReleaseTarget.Wear, 2, true))
        assertNull(next.available.value)
    }

    @Test fun switchingChannelCancelsOldCheckAndPersists() = runTest {
        val old = CompletableDeferred<ReleaseUpdate>()
        val ci = release.copy(channel = UpdateChannel.Ci)
        val updates = UpdateManager(prefs) { _, _, _, channel ->
            if (channel == UpdateChannel.Stable) old.await() else ci
        }
        updates.onForeground(this, ReleaseTarget.Phone, 12)
        testScheduler.runCurrent()
        updates.setChannel(UpdateChannel.Ci)
        old.complete(release)
        testScheduler.advanceUntilIdle()
        assertNull(updates.available.value)
        assertEquals(UpdateChannel.Ci, updates.channel.value)
        updates.onForeground(this, ReleaseTarget.Phone, 12)
        testScheduler.advanceUntilIdle()
        assertEquals(ci, updates.available.value)
        val restored = UpdateManager(prefs) { _, _, _, channel ->
            assertEquals(UpdateChannel.Ci, channel)
            ci
        }
        assertEquals(UpdateChannel.Ci, restored.channel.value)
        assertEquals(ci, restored.checkManually(ReleaseTarget.Wear, 12, false))
        restored.setChannel(UpdateChannel.Stable)
        assertEquals(UpdateChannel.Stable, restored.channel.value)
    }

    @Test fun failureIsSilentAndRetriesAfterAnHour() = runTest {
        var calls = 0
        val updates = UpdateManager(prefs) { _, _, _, _ -> calls++; ReleaseUpdate.Failed }
        repeat(2) {
            updates.onForeground(this, ReleaseTarget.Wear, 3)
            testScheduler.advanceUntilIdle()
        }
        assertEquals(1, calls)
        assertNull(updates.available.value)
        data["last_check"] = System.currentTimeMillis() - 3_601_000L
        updates.onForeground(this, ReleaseTarget.Wear, 3)
        testScheduler.advanceUntilIdle()
        assertEquals(2, calls)
    }
}
