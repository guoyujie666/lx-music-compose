package cn.guoyujie666.music.compose.core.setting

import androidx.datastore.core.DataMigration
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey

internal val SYNC_HISTORY_KEY = stringPreferencesKey("sync.history")
internal val SYNC_IP_KEY = stringPreferencesKey("sync.ipAddress")
internal val SYNC_PORT_KEY = stringPreferencesKey("sync.port")

internal object SyncHistoryPreferenceMigration : DataMigration<Preferences> {
    private val migratedKey = booleanPreferencesKey("sync.historySamplesMigrated")

    override suspend fun shouldMigrate(currentData: Preferences): Boolean =
        currentData[migratedKey] != true

    override suspend fun migrate(currentData: Preferences): Preferences =
        currentData.toMutablePreferences().apply {
            if (SYNC_HISTORY_KEY in this) {
                this[SYNC_HISTORY_KEY] = migrateLegacySyncHistory(
                    this[SYNC_HISTORY_KEY].orEmpty(),
                    this[SYNC_IP_KEY].orEmpty(),
                    this[SYNC_PORT_KEY] ?: "8088",
                )
            }
            // Mark even a clean installation, so real addresses saved in the future
            // are never mistaken for the two old samples.
            this[migratedKey] = true
        }.toPreferences()

    override suspend fun cleanUp() = Unit
}
