package cn.guoyujie666.music.compose.core.setting

import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import cn.guoyujie666.music.compose.core.model.AppSetting
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncHistoryPreferenceMigrationTest {
    private val sampleA = "http://192.168.31.12:8088"
    private val sampleB = "http://192.168.31.14:8088"
    private val samples = "$sampleA;$sampleB"
    private val other = "http://10.0.0.55:23332"

    @Test fun legacyDefaultPairIsRemovedOnlyOnceAndOtherPreferencesArePreserved() = runBlocking {
        val language = stringPreferencesKey("common.langId")
        val before = preferencesOf(SYNC_HISTORY_KEY to "$samples;无标签", language to "zh")
        assertTrue(SyncHistoryPreferenceMigration.shouldMigrate(before))
        val after = SyncHistoryPreferenceMigration.migrate(before)
        assertEquals("", after[SYNC_HISTORY_KEY])
        assertEquals("zh", after[language])
        assertFalse(SyncHistoryPreferenceMigration.shouldMigrate(after))
        val savedBothLater = after.toMutablePreferences().apply { this[SYNC_HISTORY_KEY] = samples }.toPreferences()
        assertFalse(SyncHistoryPreferenceMigration.shouldMigrate(savedBothLater))
        assertEquals(samples, savedBothLater[SYNC_HISTORY_KEY])
    }

    @Test fun actualConfiguredAddressSurvivesOldSampleMigration() = runBlocking {
        val before = preferencesOf(SYNC_HISTORY_KEY to samples, SYNC_IP_KEY to "192.168.31.14", SYNC_PORT_KEY to "8088")
        val after = SyncHistoryPreferenceMigration.migrate(before)
        assertEquals(sampleB, after[SYNC_HISTORY_KEY])
        assertEquals("192.168.31.14", after[SYNC_IP_KEY])
        val custom = preferencesOf(SYNC_HISTORY_KEY to samples, SYNC_IP_KEY to "10.0.0.55", SYNC_PORT_KEY to "23332")
        assertEquals(other, SyncHistoryPreferenceMigration.migrate(custom)[SYNC_HISTORY_KEY])
    }

    @Test fun nondefaultHistoriesAreNotErasedAndCleanInstallHasNoExamples() = runBlocking {
        for (history in listOf(sampleA, "$other;$sampleA;$sampleB", "$sampleB;$sampleA", other)) {
            val before = preferencesOf(SYNC_HISTORY_KEY to history)
            val migrated = SyncHistoryPreferenceMigration.migrate(before)
            assertEquals(history, migrated[SYNC_HISTORY_KEY])
        }
        val fresh = SyncHistoryPreferenceMigration.migrate(preferencesOf())
        assertNull(fresh[SYNC_HISTORY_KEY])
        assertFalse(SyncHistoryPreferenceMigration.shouldMigrate(fresh))
    }

    @Test fun intentionallySavedCompleteEndpointsAreCanonicalAndUniqueInMostRecentOrder() {
        val initial = AppSetting(syncHistory = "无标签;$other")
        val saved = initial.saveServerSyncAddress(" 192.168.031.12 ", "08088")
        assertEquals("192.168.31.12", saved.syncIpAddress)
        assertEquals("8088", saved.syncPort)
        assertEquals(listOf(sampleA, other), syncHistoryEntries(saved.syncHistory))
        assertEquals(saved, saved.saveServerSyncAddress("192.168.31.12", "8088"))
        val reselected = saved.saveServerSyncAddress("10.0.0.55", "23332")
        assertEquals(listOf(other, sampleA), syncHistoryEntries(reselected.syncHistory))
        assertEquals(listOf(other, sampleA), syncHistoryEntries(rememberSyncAddress(saved.syncHistory, other)))
    }

    @Test fun malformedOrIncompleteInputDoesNotCreateHistoryOrMutateSavedAddress() {
        val saved = AppSetting().saveServerSyncAddress("10.0.0.55", "23332")
        for ((host, port) in listOf(
            "" to "8088", "192.168.1" to "8088", "1.2.3.256" to "8088", "1.2.3. 4" to "8088",
            "1.2.3.-1" to "8088", "https://10.0.0.55" to "8088", "10.0.0.55" to "",
            "10.0.0.55" to "0", "10.0.0.55" to "65536", "10.0.0.55" to "+8088",
        )) {
            assertNull(serverSyncAddress(host, port))
            assertEquals(saved, saved.saveServerSyncAddress(host, port))
        }
        assertEquals("http://255.255.255.255:65535", serverSyncAddress("255.255.255.255", "65535")?.url)
    }
}
