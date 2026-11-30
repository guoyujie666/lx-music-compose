package cn.guoyujie666.music.compose.core.setting

import cn.guoyujie666.music.compose.core.model.AppSetting
import org.junit.Assert.assertEquals
import org.junit.Test

class ListAndSyncOptionsTest {
    @Test fun listPositionKeepsBothValidValuesAndResetsLegacyNoneToDefault() {
        assertEquals("top", storedListPosition("top"))
        assertEquals("bottom", storedListPosition("bottom"))
        for (old in listOf(null, "none", "无标签", "")) {
            assertEquals(AppSetting().listAddMusicLocationType, storedListPosition(old))
        }
    }

    @Test fun historyPreservesOrderAndEndpointsWhileRemovingOnlyBlankDuplicateOrPlaceholderEntries() {
        val a = "http://192.168.31.12:8088"
        val b = "https://example.org:443"
        val entries = syncHistoryEntries(" 无标签 ;$a; ; $b ;$a;")
        assertEquals(listOf(a, b), entries)
        assertEquals(entries, syncHistoryEntries(entries.joinToString(";")))
    }

    @Test fun emptyHistoryHasNoSelectablePlaceholdersOrInventedEndpoints() {
        assertEquals(emptyList<String>(), syncHistoryEntries(AppSetting().syncHistory))
        assertEquals(emptyList<String>(), syncHistoryEntries(";无标签;"))
    }
}
