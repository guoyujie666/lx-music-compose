package cn.guoyujie666.music.compose.ui.playdetail

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import cn.guoyujie666.music.compose.core.model.AppSetting
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.model.MusicInfoMetaOnline
import cn.guoyujie666.music.compose.core.player.PlaybackQueueEntry
import cn.guoyujie666.music.compose.core.player.PlaybackQueueSnapshot
import cn.guoyujie666.music.compose.ui.i18n.Strings
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** Guard the shared LibrarySongRow presentation, not only playback behavior. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
class PlaybackQueuePresentationUiTest {
    @get:Rule val ui = createComposeRule()

    private val scheduled = PlaybackQueueEntry(10, MusicInfo(
        id = "request", name = "Requested song", singer = "Guest artist", source = "kw",
        interval = "03:47", meta = MusicInfoMetaOnline("request", "Guest album")
    ))
    private val first = PlaybackQueueEntry(11, MusicInfo(
        id = "first", name = "First song", singer = "First artist", source = "tx",
        interval = "04:12", meta = MusicInfoMetaOnline("first", "First album")
    ))
    private val current = PlaybackQueueEntry(12, MusicInfo.local(
        "current", "Current song", "Current artist", interval = "01:29"
    ))
    private val last = PlaybackQueueEntry(13, MusicInfo(
        id = "last", name = "Last song", singer = "Last artist", source = "wy",
        interval = "05:21", meta = MusicInfoMetaOnline("last", "Last album")
    ))

    private lateinit var expectedShapes: Map<Long, Shape>

    private fun mount(settings: AppSetting) {
        ui.setContent {
            MaterialTheme {
                // LibrarySongRow uses these same M3 Expressive segment shapes.
                // Derive the expected per-section first/middle/last/single roles
                // from the theme rather than a hardcoded radius or screenshot.
                val shapes = mapOf(
                    scheduled.key to ListItemDefaults.segmentedShapes(0, 1).shape,
                    first.key to ListItemDefaults.segmentedShapes(0, 3).shape,
                    current.key to ListItemDefaults.segmentedShapes(1, 3).shape,
                    last.key to ListItemDefaults.segmentedShapes(2, 3).shape,
                )
                SideEffect { expectedShapes = shapes }
                PlaybackQueueSheet(
                    snapshot = PlaybackQueueSnapshot(later = listOf(scheduled),
                        regular = listOf(first, current, last), current = current),
                    onDismiss = {},
                    onPlay = { false },
                    onRemove = { false },
                    rowSettings = settings,
                )
            }
        }
        ui.onNodeWithText(Strings.get("playback_queue")).assertIsDisplayed()
    }

    private fun row(key: Long) = ui.onNodeWithTag("queueRow:$key", useUnmergedTree = true)
    private fun inRow(key: Long, text: String) = ui.onNode(
        hasText(text) and hasAnyAncestor(hasTestTag("queueRow:$key")),
        useUnmergedTree = true,
    )

    @Test fun sectionsUseLibrarySegmentRolesIndicesCurrentMarkerAndEnabledMetadata() {
        mount(AppSetting(listIsShowSource = true, listIsShowAlbumName = true, listIsShowInterval = true))
        for (entry in listOf(scheduled, first, current, last)) {
            val actual = row(entry.key).assertIsDisplayed().fetchSemanticsNode().config[SemanticsProperties.Shape]
            assertEquals("shape role for queue placement ${entry.key}", expectedShapes[entry.key], actual)
        }
        inRow(scheduled.key, "1").assertIsDisplayed()
        inRow(first.key, "1").assertIsDisplayed()
        inRow(last.key, "3").assertIsDisplayed()
        inRow(current.key, "2").assertDoesNotExist()
        ui.onNode(
            hasStateDescription(Strings.get("library_current_song")) and hasAnyAncestor(hasTestTag("queueRow:${current.key}")),
            useUnmergedTree = true,
        ).assertIsDisplayed()
        inRow(scheduled.key, "KW · Guest artist · Guest album").assertIsDisplayed()
        inRow(first.key, "QQ · First artist · First album").assertIsDisplayed()
        inRow(last.key, "WY · Last artist · Last album").assertIsDisplayed()
        inRow(current.key, "Current artist").assertIsDisplayed()
        for (entry in listOf(scheduled, first, current, last)) {
            inRow(entry.key, requireNotNull(entry.song.interval)).assertIsDisplayed()
        }
    }

    @Test fun disabledMetadataOptionsHideSourceAlbumDurationButKeepArtistAndIndices() {
        mount(AppSetting(listIsShowSource = false, listIsShowAlbumName = false, listIsShowInterval = false))
        inRow(scheduled.key, "1").assertIsDisplayed()
        inRow(first.key, "1").assertIsDisplayed()
        inRow(last.key, "3").assertIsDisplayed()
        for (entry in listOf(scheduled, first, current, last)) {
            inRow(entry.key, entry.song.singer).assertIsDisplayed()
            inRow(entry.key, requireNotNull(entry.song.interval)).assertDoesNotExist()
        }
        ui.onNodeWithText("Guest album", substring = true, useUnmergedTree = true).assertDoesNotExist()
        ui.onNodeWithText("QQ ·", substring = true, useUnmergedTree = true).assertDoesNotExist()
    }
}
