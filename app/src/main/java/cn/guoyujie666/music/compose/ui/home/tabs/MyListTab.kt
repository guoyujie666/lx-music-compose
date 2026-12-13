@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package cn.guoyujie666.music.compose.ui.home.tabs

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.ui.common.HomeTopAppBar
import cn.guoyujie666.music.compose.ui.common.swapEntrance
import cn.guoyujie666.music.compose.ui.common.MusicToggleSheet
import cn.guoyujie666.music.compose.ui.common.PlaylistNameDialog
import cn.guoyujie666.music.compose.ui.home.viewmodel.PlayerViewModel
import cn.guoyujie666.music.compose.ui.home.viewmodel.SettingsViewModel
import cn.guoyujie666.music.compose.ui.home.viewmodel.UserListViewModel
import cn.guoyujie666.music.compose.ui.home.LocalMiniPlayerBottomPadding
import cn.guoyujie666.music.compose.ui.i18n.t
import kotlinx.coroutines.launch
import kotlin.math.abs

private fun songKey(song: MusicInfo) = "song:${song.id}"

private class LibraryDrop(val key: String, val top: Float) {
    val remaining = Animatable(1f)
    fun offset(slotTop: Int): Float = (top - slotTop) * remaining.value
}

internal data class LibraryDrag(
    val key: String,
    val originalIndex: Int,
    val index: Int,
    val top: Float,
    val height: Int,
    val hasMoved: Boolean = false,
) {
    private val center: Float get() = top + height / 2f

    fun target(items: List<LazyListItemInfo>): LazyListItemInfo? {
        // Wait until the latest order has been measured before interpreting its indices.
        if (items.none { it.key == key && it.index == index }) return null
        return items.minByOrNull { abs(it.offset + it.size / 2f - center) }
    }

    fun edgeScrollFraction(viewportStart: Int, viewportEnd: Int, edgeSize: Float): Float {
        if (!hasMoved) return 0f
        val edge = minOf(edgeSize, (viewportEnd - viewportStart) / 2f)
        if (edge <= 0f) return 0f
        val towardStart = (viewportStart + edge - center).coerceIn(0f, edge)
        val towardEnd = (center - viewportEnd + edge).coerceIn(0f, edge)
        return (towardEnd - towardStart) / edge
    }
}

/** Ported from RN's sortListMusicInfo — locale-aware sort with random shuffle. */
internal fun sortList(
    list: List<MusicInfo>,
    field: String,
    sortType: String,
    locale: java.util.Locale = java.util.Locale.getDefault()
): List<MusicInfo> {
    val data = list.toMutableList()
    if (sortType == "random") {
        data.shuffle()
        return data
    }
    fun durationSeconds(song: MusicInfo): Long {
        val parts = song.interval?.split(':') ?: return 0L
        return parts.fold(0L) { seconds, part ->
            seconds * 60 + (part.trim().toLongOrNull()?.takeIf { it >= 0 } ?: return 0L)
        }
    }
    val collator = java.text.Collator.getInstance(locale)
    val asc = sortType == "up"
    when (field) {
        "time" -> {
            val byDuration = compareBy<MusicInfo>(::durationSeconds)
            data.sortWith(if (asc) byDuration else byDuration.reversed())
        }
        "name", "singer", "source" -> {
            val getter: (MusicInfo) -> String = when (field) {
                "name" -> { s -> s.name }
                "singer" -> { s -> s.singer }
                else -> { s -> s.source }
            }
            data.sortWith { a, b ->
                val va = getter(a); val vb = getter(b)
                if (asc) collator.compare(va, vb) else collator.compare(vb, va)
            }
        }
        "album" -> {
            val getter: (MusicInfo) -> String = { s -> s.meta.albumName }
            data.sortWith { a, b ->
                val va = getter(a); val vb = getter(b)
                if (asc) collator.compare(va, vb) else collator.compare(vb, va)
            }
        }
    }
    return data
}

@Composable
fun MyListTab(modifier: Modifier = Modifier, isActivePage: Boolean = true) {
    val playerVM: PlayerViewModel = hiltViewModel()
    val userListVM: UserListViewModel = hiltViewModel()
    val settingsVM: SettingsViewModel = hiltViewModel()
    val settings by settingsVM.settings.collectAsState()
    val currentMusic by playerVM.currentMusicInfo.collectAsState()
    val currentMusicId = currentMusic?.musicInfo?.id ?: ""
    val currentMusicListId = currentMusic?.listId ?: ""
    val userLists by userListVM.userLists.collectAsState()
    val syncingIds by userListVM.syncingIds.collectAsState()
    val songsVersion by userListVM.songsVersion.collectAsState()

    var selectedListId by rememberSaveable { mutableStateOf("default") }
    var isMultiSelect by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(setOf<String>()) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var isSearching by rememberSaveable { mutableStateOf(false) }
    var selectRangeMode by remember { mutableStateOf(false) }
    var rangeStartId by remember { mutableStateOf<String?>(null) }
    var showPlaylistSheet by remember { mutableStateOf(false) }

    // Dialog states
    var showAddToDialog by remember { mutableStateOf(false) }
    var showMoveToDialog by remember { mutableStateOf(false) }
    var showSongDetailDialog by remember { mutableStateOf(false) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var showListMenu by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showRemoveDialog by remember { mutableStateOf(false) }
    var isReorderMode by remember { mutableStateOf(false) }
    var showSortDialog by remember { mutableStateOf(false) }
    var showDuplicateDialog by remember { mutableStateOf(false) }
    var showToggleSourceDialog by remember { mutableStateOf(false) }
    var showMultiAddDialog by remember { mutableStateOf(false) }
    var showMultiMoveDialog by remember { mutableStateOf(false) }
    var pendingSong by remember { mutableStateOf<MusicInfo?>(null) }

    // allLists = builtin ("default", "love") + user lists from SongListManager
    val allLists = listOf(ListTabData("default", t("trial_list")), ListTabData("love", t("my_favorites"))) +
        userLists.map { ListTabData(it.id, it.name) }
    val activeList = allLists.firstOrNull { it.id == selectedListId } ?: allLists.first()
    val activeListId = activeList.id

    // Load songs for current list reactively (songsVersion triggers reload on changes)
    var refreshTick by remember { mutableStateOf(0) }
    val defaultListVersion by playerVM.defaultListVersion.collectAsState()
    val allSongs = remember(activeListId, songsVersion, defaultListVersion, userLists, refreshTick) {
        when (activeListId) {
            "default" -> playerVM.getDefaultList()
            "love" -> userListVM.getSongs("love")
            else -> userListVM.getSongs(activeListId)
        }
    }
    val songs = if (searchQuery.isBlank()) allSongs
        else allSongs.filter { it.name.contains(searchQuery, ignoreCase = true) || it.singer.contains(searchQuery, ignoreCase = true) }

    fun isSelected(id: String) = id in selectedIds
    fun toggleSelect(id: String) { selectedIds = if (isSelected(id)) selectedIds - id else selectedIds + id }
    fun selectRange(fromIdx: Int, toIdx: Int) {
        val (lo, hi) = minOf(fromIdx, toIdx) to maxOf(fromIdx, toIdx)
        selectedIds = selectedIds + songs.slice(lo..hi).map { it.id }.toSet()
    }

    fun handleSongTap(idx: Int, song: MusicInfo) {
        if (!isMultiSelect) {
            val queueIndex = allSongs.indexOfFirst { it.id == song.id && it.source == song.source }
            if (queueIndex >= 0) playerVM.playInList(activeListId, allSongs, queueIndex)
            return
        }
        if (!selectRangeMode) {
            toggleSelect(song.id)
            return
        }
        val startIndex = songs.indexOfFirst { it.id == rangeStartId }
        if (startIndex < 0) {
            rangeStartId = song.id
            selectedIds = setOf(song.id)
        } else {
            selectRange(startIndex, idx)
            rangeStartId = null
        }
    }

    fun deleteSongs(ids: Set<String>) {
        if (activeListId == "default") {
            playerVM.removeFromDefaultList(ids)
        } else {
            userListVM.removeSongs(activeListId, ids)
        }
        // If deleting the currently playing song, skip to next
        if (currentMusicListId == activeListId && currentMusicId in ids) {
            val remaining = if (activeListId == "default") playerVM.getDefaultList()
                else userListVM.getSongs(activeListId)
            if (remaining.isEmpty()) {
                playerVM.stop()
            } else {
                playerVM.playNext()
            }
        }
        selectedIds = emptySet()
        rangeStartId = null
        refreshTick++
    }

    val context = LocalContext.current
    // Pre-resolve toast strings (t() is @Composable)
    val importOk = t("setting_import_success")
    val importFail = t("setting_import_failed")
    val exportOk = t("setting_export_success")
    val exportFail = t("setting_export_failed")

    // A single-list backup goes into the selected list. A full backup restores its own lists.
    val importListLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val result = userListVM.backupManager.importLists(uri, singleListDestination = activeListId)
        if (result != null) {
            playerVM.addToDefaultList(result.defaultListSongs)
            Toast.makeText(context, importOk, Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(context, importFail, Toast.LENGTH_SHORT).show()
        }
    }

    val exportListLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("*/*")
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val ok = userListVM.backupManager.exportSingleList(uri, activeListId, activeList.name, allSongs)
        Toast.makeText(context, if (ok) exportOk else exportFail, Toast.LENGTH_SHORT).show()
    }

    val listState = key(activeListId, searchQuery) { rememberLazyListState() }
    val reorderSongs = remember(activeListId) { mutableStateListOf<MusicInfo>() }
    var reorderBaseline by remember(activeListId) { mutableStateOf(emptyList<MusicInfo>()) }
    var drag by remember(activeListId) { mutableStateOf<LibraryDrag?>(null) }
    val draggedKey by remember(activeListId) { derivedStateOf { drag?.key } }
    var drop by remember(activeListId) { mutableStateOf<LibraryDrop?>(null) }
    val settleSpec = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    LaunchedEffect(drop) {
        val released = drop ?: return@LaunchedEffect
        released.remaining.animateTo(0f, settleSpec)
        if (drop === released) drop = null
    }
    val density = LocalDensity.current
    val playerPadding = LocalMiniPlayerBottomPadding.current
    val dragEdgePx = with(density) { 64.dp.toPx() }
    val maxDragScrollSpeed = with(density) { 900.dp.toPx() }

    fun startReorder() {
        reorderBaseline = allSongs
        reorderSongs.clear()
        reorderSongs.addAll(allSongs)
        isReorderMode = true
    }

    fun finishReorder() {
        drop = null
        drag = null
        if (reorderSongs.toList() != reorderBaseline) {
            val latest = if (activeListId == "default") playerVM.getDefaultList() else userListVM.getSongs(activeListId)
            val latestById = latest.associateBy { it.id }
            val reordered = reorderSongs.mapNotNull { latestById[it.id] }
            val reorderedIds = reordered.mapTo(mutableSetOf()) { it.id }
            val order = reordered.iterator()
            // Keep tracks added during reordering in the slots they occupy in the latest list.
            val result = latest.map { if (it.id in reorderedIds && order.hasNext()) order.next() else it }
            if (result != latest) {
                if (activeListId == "default") playerVM.sortDefaultList(result) else userListVM.setSongs(activeListId, result)
                refreshTick++
            }
        }
        isReorderMode = false
        listState.requestScrollToItem(0)
    }

    fun moveSong(from: Int, to: Int) {
        if (from != to && from in reorderSongs.indices && to in reorderSongs.indices) {
            val first = listState.firstVisibleItemIndex
            val offset = listState.firstVisibleItemScrollOffset
            reorderSongs.add(to, reorderSongs.removeAt(from))
            // Keep the viewport at the same slot if its first keyed row moves.
            listState.requestScrollToItem(first, offset)
        }
    }

    fun releaseDrag(cancelled: Boolean) {
        val moving = drag ?: return
        if (cancelled) moveSong(moving.index, moving.originalIndex)
        // Use the live slot offset: a final move can be waiting for the next layout pass.
        drop = LibraryDrop(moving.key, moving.top)
        drag = null
    }

    fun updateDraggedPosition() {
        val moving = drag ?: return
        val target = moving.target(listState.layoutInfo.visibleItemsInfo) ?: return
        if (target.index == moving.index || reorderSongs.getOrNull(target.index)?.let { songKey(it) } != target.key) return
        moveSong(moving.index, target.index)
        drag = moving.copy(index = target.index)
    }

    LaunchedEffect(activeListId, draggedKey, playerPadding, density) {
        if (draggedKey == null) return@LaunchedEffect
        var lastFrame = withFrameNanos { it }
        while (drag != null) {
            val frame = withFrameNanos { it }
            val moving = drag ?: break
            val elapsed = ((frame - lastFrame) / 1_000_000_000f).coerceIn(0f, 0.032f)
            lastFrame = frame
            val layout = listState.layoutInfo
            val playableEnd = layout.viewportEndOffset - with(density) { playerPadding.roundToPx() }
            val speed = moving.edgeScrollFraction(layout.viewportStartOffset, playableEnd, dragEdgePx)
            if (speed != 0f) listState.scrollBy(speed * maxDragScrollSpeed * elapsed)
            updateDraggedPosition()
        }
    }

    fun closeSearch() {
        searchQuery = ""
        isSearching = false
        listState.requestScrollToItem(0)
    }

    fun closeSelection() {
        isMultiSelect = false
        selectedIds = emptySet()
        rangeStartId = null
        listState.requestScrollToItem(0)
    }

    BackHandler(enabled = isActivePage && (isSearching || isMultiSelect || isReorderMode)) {
        when {
            isSearching -> closeSearch()
            isMultiSelect -> closeSelection()
            isReorderMode -> finishReorder()
        }
    }

    val visibleSongs = if (isReorderMode) reorderSongs else songs
    val songIndices = remember(allSongs) { allSongs.mapIndexed { index, song -> song.id to index }.toMap() }
    val scheme = MaterialTheme.colorScheme
    val topBarScroll = TopAppBarDefaults.pinnedScrollBehavior()
    Column(modifier.fillMaxSize().nestedScroll(topBarScroll.nestedScrollConnection), horizontalAlignment = Alignment.CenterHorizontally) {
        if (isSearching) {
            LibrarySearchBar(searchQuery, { searchQuery = it }, ::closeSearch)
        } else {
            HomeTopAppBar(
                title = t(when {
                    isMultiSelect -> "select"
                    isReorderMode -> "change_position"
                    else -> "tab_library"
                }),
                navigationIcon = {
                    if (isMultiSelect) {
                        IconButton(onClick = ::closeSelection) { Icon(Icons.Rounded.Close, t("cancel")) }
                    }
                },
                actions = {
                    when {
                        isReorderMode -> TextButton(onClick = ::finishReorder) { Text(t("done")) }
                        !isMultiSelect -> {
                            FilledIconButton(onClick = { showCreateDialog = true }) {
                                Icon(Icons.Rounded.Add, t("new_playlist"))
                            }
                            Box {
                                IconButton(onClick = { showListMenu = true }) {
                                    Icon(Icons.Rounded.MoreVert, t("library_playlist_actions"))
                                }
                                val onlineList = userLists.firstOrNull { it.id == activeListId && it.source != null }
                                val syncTip = t("list_update_tip", "name" to activeList.name)
                                LibraryPlaylistMenu(
                                    expanded = showListMenu,
                                    onDismiss = { showListMenu = false },
                                    canRenameOrRemove = activeListId !in setOf("default", "love"),
                                    syncing = activeListId in syncingIds,
                                    onRename = { showRenameDialog = true },
                                    onSort = { showSortDialog = true },
                                    onDuplicates = { showDuplicateDialog = true },
                                    onSync = onlineList?.let { list ->
                                        { Toast.makeText(context, syncTip, Toast.LENGTH_SHORT).show(); userListVM.syncList(list) }
                                    },
                                    onImport = { importListLauncher.launch(arrayOf("application/octet-stream", "application/json", "*/*")) },
                                    onExport = { exportListLauncher.launch("lx_list_part_${activeList.name}.lxmc") },
                                    onRemove = { showRemoveDialog = true },
                                )
                            }
                        }
                    }
                },
                scrollBehavior = topBarScroll,
            )
        }

        Column(Modifier.widthIn(max = 760.dp).fillMaxWidth().weight(1f)) {
            if (isMultiSelect) {
                Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                    LibrarySelectionModes(range = selectRangeMode, onModeChange = {
                        selectRangeMode = it
                        rangeStartId = null
                    })
                }
            }
            when {
                isReorderMode -> Text(t("library_reorder_hint"),
                    style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp))
                isSearching -> Text(t("songs_count", "n" to "${songs.size}"),
                    style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            }

            Box(Modifier.fillMaxWidth().weight(1f).swapEntrance(activeListId)) {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    state = listState,
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 4.dp,
                        // Let the last song scroll clear of the floating actions.
                        bottom = playerPadding + if (isMultiSelect) FloatingToolbarDefaults.ContainerSize + 16.dp else 16.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
                    userScrollEnabled = draggedKey == null,
                ) {
                    if (!isSearching && !isMultiSelect && !isReorderMode) {
                        item(key = "library-header", contentType = "header") {
                            Column(
                                Modifier.padding(bottom = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                LibraryPlaylistCard(activeList, allSongs.size, activeListId in syncingIds) { showPlaylistSheet = true }
                                LibraryActions(
                                    hasSongs = allSongs.isNotEmpty(), canReorder = allSongs.size > 1,
                                    onSearch = { isSearching = true }, onSelect = { isMultiSelect = true }, onReorder = ::startReorder,
                                )
                            }
                        }
                    }
                    if (visibleSongs.isEmpty()) {
                        item(key = "library-empty", contentType = "empty") { LibraryEmptyState(searchQuery) }
                    }
                    itemsIndexed(visibleSongs, key = { _, song -> songKey(song) }, contentType = { _, _ -> "song" }) { index, song ->
                        val key = songKey(song)
                        val rowModifier = when {
                            draggedKey == key -> Modifier.zIndex(1f).graphicsLayer {
                                val moving = drag
                                val item = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }
                                translationY = if (moving != null && item != null) moving.top - item.offset else 0f
                            }
                            drop?.key == key -> Modifier.zIndex(0.5f).graphicsLayer {
                                val item = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }
                                translationY = if (item == null) 0f else drop?.takeIf { it.key == key }?.offset(item.offset) ?: 0f
                            }
                            isReorderMode -> Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null)
                            else -> Modifier
                        }
                        LibrarySongRow(
                            song = song,
                            index = if (isReorderMode) index else songIndices[song.id] ?: index,
                            segmentIndex = index, segmentCount = visibleSongs.size,
                            showAlbum = settings.listIsShowAlbumName,
                            showSource = settings.listIsShowSource,
                            showDuration = settings.listIsShowInterval,
                            current = currentMusicId == song.id && currentMusicListId == activeListId,
                            onClick = if (isReorderMode) null else ({ handleSongTap(index, song) }),
                            modifier = rowModifier,
                            checked = if (isMultiSelect) isSelected(song.id) else null,
                            rangeStart = isMultiSelect && rangeStartId == song.id,
                            dragHandle = if (isReorderMode) ({
                                LibraryDragHandle(
                                    songId = song.id,
                                    onStart = {
                                        val item = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }
                                        if (item != null && item.index == index) {
                                            val settling = drop?.takeIf { it.key == key }
                                            val top = item.offset + (settling?.offset(item.offset) ?: 0f)
                                            if (settling != null) drop = null
                                            drag = LibraryDrag(key, index, index, top, item.size)
                                        }
                                    },
                                    onDrag = { delta ->
                                        drag = drag?.let { it.copy(top = it.top + delta, hasMoved = true) }
                                        updateDraggedPosition()
                                    },
                                    onEnd = { releaseDrag(cancelled = false) },
                                    onCancel = { releaseDrag(cancelled = true) },
                                    onMoveUp = if (draggedKey == null && index > 0) ({ moveSong(index, index - 1) }) else null,
                                    onMoveDown = if (draggedKey == null && index < reorderSongs.lastIndex) ({ moveSong(index, index + 1) }) else null,
                                )
                            }) else null,
                            actions = if (!isReorderMode && !isMultiSelect) ({
                                LibrarySongActions(
                                    song = song,
                                    onPlay = { handleSongTap(index, song) },
                                    onAdd = { pendingSong = song; showAddToDialog = true },
                                    onMove = { pendingSong = song; showMoveToDialog = true },
                                    onToggleSource = { pendingSong = song; showToggleSourceDialog = true },
                                    onDetails = { pendingSong = song; showSongDetailDialog = true },
                                    onDelete = { deleteSongs(setOf(song.id)) },
                                )
                            }) else null,
                        )
                    }
                }
                if (isMultiSelect) {
                    LibrarySelectionToolbar(
                        count = selectedIds.size,
                        onInvert = { selectedIds = songs.map { it.id }.toSet() - selectedIds; rangeStartId = null },
                        onAdd = { showMultiAddDialog = true }, onMove = { showMultiMoveDialog = true },
                        onDelete = { deleteSongs(selectedIds) },
                        modifier = Modifier.align(Alignment.BottomCenter).padding(start = 16.dp, end = 16.dp, bottom = 8.dp + playerPadding),
                    )
                }
            }
        }
    }

    if (showPlaylistSheet) {
        LibraryPlaylistSheet(
            lists = allLists, activeId = activeListId,
            count = { id -> if (id == "default") playerVM.getDefaultList().size else userListVM.getSongCount(id) },
            onDismiss = { showPlaylistSheet = false },
            onSelect = { selectedListId = it; showPlaylistSheet = false },
        )
    }

    val choosingDestination = showAddToDialog || showMoveToDialog || showMultiAddDialog || showMultiMoveDialog
    if (choosingDestination && !showCreateDialog) {
        val moving = showMoveToDialog || showMultiMoveDialog
        val multiple = showMultiAddDialog || showMultiMoveDialog
        val tracks = if (multiple) allSongs.filter { it.id in selectedIds } else listOfNotNull(pendingSong)
        val destinations = allLists.filter { it.id != activeListId }
        val defaultTracks = playerVM.getDefaultList()

        fun closeDestination() {
            showAddToDialog = false
            showMoveToDialog = false
            showMultiAddDialog = false
            showMultiMoveDialog = false
            pendingSong = null
        }

        LibraryDestinationDialog(
            moving = moving,
            destinations = destinations,
            count = { id -> if (id == "default") defaultTracks.size else userListVM.getSongCount(id) },
            enabled = { id ->
                val song = tracks.singleOrNull()
                !showMoveToDialog || song == null || if (id == "default") {
                    defaultTracks.none { it.id == song.id }
                } else {
                    !userListVM.containsSong(id, song.id)
                }
            },
            onDismiss = ::closeDestination,
            onCreate = if (showMultiMoveDialog) null else ({ showCreateDialog = true }),
            onSelect = { id ->
                tracks.forEach { song ->
                    when {
                        id == "default" -> {
                            playerVM.addToTempPlayList(song)
                            if (showMultiMoveDialog && activeListId != "default") userListVM.removeSong(activeListId, song.id)
                        }
                        moving && activeListId != "default" -> userListVM.moveSong(activeListId, id, song)
                        else -> userListVM.addSong(id, song)
                    }
                }
                if (multiple) closeSelection()
                closeDestination()
            },
        )
    }

    // ── Song detail dialog ─────────────────────────────────────
    if (showSongDetailDialog && pendingSong != null) {
        val s = pendingSong!!
        AlertDialog(
            onDismissRequest = { showSongDetailDialog = false },
            title = { Text(s.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = {
                Column {
                    Text("${t("artist")}: ${s.singer}", style = MaterialTheme.typography.bodyMedium)
                    Text("${t("source")}: ${s.source}", style = MaterialTheme.typography.bodyMedium)
                    Text("${t("duration")}: ${s.interval ?: "--:--"}", style = MaterialTheme.typography.bodyMedium)
                    if (s.meta.albumName.isNotEmpty())
                        Text("${t("album")}: ${s.meta.albumName}", style = MaterialTheme.typography.bodyMedium)
                    Text("ID: ${s.id}", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = { TextButton(onClick = { showSongDetailDialog = false }) { Text(t("close")) } }
        )
    }

    if (showRenameDialog) {
        PlaylistNameDialog(
            title = t("list_rename"),
            confirmLabel = t("confirm"),
            initialName = activeList.name,
            onDismiss = { showRenameDialog = false },
            onConfirm = { name ->
                if (name != activeList.name) userListVM.renameList(activeListId, name)
                showRenameDialog = false
            },
        )
    }

    // ── Remove list confirmation dialog ────────────────────────
    if (showRemoveDialog && activeListId !in setOf("default", "love")) {
        AlertDialog(
            onDismissRequest = { showRemoveDialog = false },
            title = { Text(t("list_remove")) },
            text = { Text(t("list_remove_tip", "name" to activeList.name)) },
            confirmButton = {
                TextButton(onClick = {
                    userListVM.deleteList(activeListId)
                    selectedListId = "default"
                    showRemoveDialog = false
                }) { Text(t("list_remove_tip_button"), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { showRemoveDialog = false }) { Text(t("cancel")) } }
        )
    }

    if (showSortDialog) {
        LibrarySortDialog(onDismiss = { showSortDialog = false }) { field, order ->
            val sorted = sortList(allSongs, field, order)
            if (activeListId == "default") {
                playerVM.sortDefaultList(sorted)
            } else {
                userListVM.setSongs(activeListId, sorted)
            }
            refreshTick++
            listState.requestScrollToItem(0)
            showSortDialog = false
        }
    }

    if (showDuplicateDialog) {
        LibraryDuplicatesSheet(
            songs = allSongs,
            currentSongId = currentMusicId.takeIf { currentMusicListId == activeListId },
            onDismiss = { showDuplicateDialog = false },
            onPlay = { index -> playerVM.playInList(activeListId, allSongs, index) },
            onRemove = ::deleteSongs,
        )
    }

    if (showCreateDialog) {
        PlaylistNameDialog(
            title = t("new_playlist"),
            confirmLabel = t("create"),
            maxLength = 50,
            onDismiss = { showCreateDialog = false },
            onConfirm = { name ->
                userListVM.createList(name)
                showCreateDialog = false
            },
        )
    }

    if (showToggleSourceDialog && pendingSong != null) {
        val song = pendingSong!!
        MusicToggleSheet(
            song = song,
            allSongs = allSongs,
            onDismiss = { showToggleSourceDialog = false; pendingSong = null },
            onReplace = { old: MusicInfo, new: MusicInfo ->
                if (activeListId == "default") {
                    playerVM.replaceInDefaultList(old, new)
                } else {
                    val origIdx = allSongs.indexOfFirst { s -> s.id == old.id }
                    userListVM.toggleSourceInList(
                        listId = activeListId,
                        oldSong = old,
                        newSong = new,
                        oldIndex = origIdx,
                        onDuplicateConfirm = { true }
                    )
                }
                refreshTick++
            },
            searchMusic = userListVM::searchForToggleSource,
        )
    }
}
