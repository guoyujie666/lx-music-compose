package cn.guoyujie666.music.compose.ui.comment

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.guoyujie666.music.compose.core.model.MusicInfo
import cn.guoyujie666.music.compose.core.music.CommentSort
import cn.guoyujie666.music.compose.core.music.SongCommentsState
import cn.guoyujie666.music.compose.ui.common.AppBarBackButton
import cn.guoyujie666.music.compose.ui.common.appBarSurfaceColors
import cn.guoyujie666.music.compose.ui.common.withoutBottom
import cn.guoyujie666.music.compose.ui.i18n.t
import cn.guoyujie666.music.compose.ui.playdetail.components.pageSurfaceColor
import kotlinx.coroutines.launch

private val CommentMaxWidth = 720.dp

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun CommentPage(
    song: MusicInfo?,
    subtitle: String,
    comments: SongCommentsState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onLoadMore: (CommentSort) -> Unit,
    onRetry: (CommentSort) -> Unit,
    onImageSave: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val pager = rememberPagerState(pageCount = { CommentSort.entries.size })
    val scope = rememberCoroutineScope()
    var activeImage by remember(song?.source, song?.id, song?.meta?.songId) { mutableStateOf<CommentImageOrigin?>(null) }
    val interactive = activeImage == null
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(canScroll = { activeImage == null })
    BoxWithConstraints(modifier.fillMaxSize()) {
        val gutter = when {
            maxWidth >= 840.dp -> 32.dp
            maxWidth >= 600.dp -> 24.dp
            else -> 16.dp
        }
        val sideInset = (maxWidth - CommentMaxWidth).coerceAtLeast(0.dp) / 2
        Scaffold(
            modifier = Modifier.fillMaxSize().nestedScroll(scroll.nestedScrollConnection)
                .then(if (interactive) Modifier else Modifier.semantics { hideFromAccessibility() }),
            containerColor = pageSurfaceColor(),
            contentColor = MaterialTheme.colorScheme.onSurface,
            topBar = {
                MediumFlexibleTopAppBar(
                    title = { Text(t("comments"), modifier = Modifier.semantics { heading() }) },
                    subtitle = if (subtitle.isBlank()) null else ({
                        Text(subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }),
                    navigationIcon = { AppBarBackButton(onBack, enabled = interactive) },
                    actions = {
                        IconButton(onClick = onRefresh, enabled = interactive && song != null) {
                            Icon(Icons.Rounded.Refresh, contentDescription = t("refresh"))
                        }
                    },
                    windowInsets = TopAppBarDefaults.windowInsets.union(WindowInsets(left = sideInset, right = sideInset)),
                    colors = appBarSurfaceColors(),
                    scrollBehavior = scroll,
                )
            },
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding.withoutBottom()).consumeWindowInsets(padding), contentAlignment = Alignment.TopCenter) {
                Column(Modifier.widthIn(max = CommentMaxWidth).fillMaxSize()) {
                    PrimaryTabRow(selectedTabIndex = pager.currentPage) {
                        CommentSort.entries.forEachIndexed { index, sort ->
                            CommentSortTab(
                                selected = pager.currentPage == index,
                                label = t(if (sort == CommentSort.HOT) "hot" else "new"),
                                total = comments.page(sort).total,
                                enabled = interactive && song != null,
                                onClick = { scope.launch { pager.animateScrollToPage(index) } },
                            )
                        }
                    }
                    if (song == null) {
                        CommentStatus(t("comment_no_song"), Icons.Rounded.MusicNote, Modifier.fillMaxSize().padding(bottom = padding.calculateBottomPadding()).padding(gutter))
                    } else {
                        HorizontalPager(pager, modifier = Modifier.fillMaxSize(), userScrollEnabled = interactive) { page ->
                            val sort = CommentSort.entries[page]
                            key(song.source, song.id, song.meta.songId) {
                                CommentList(
                                    state = comments.page(sort), gutter = gutter,
                                    bottomInset = padding.calculateBottomPadding(),
                                    prefetch = interactive && page == pager.settledPage,
                                    onLoadMore = { onLoadMore(sort) }, onRetry = { onRetry(sort) },
                                    activeImage = activeImage, onImageOpen = { activeImage = it }, onImageSave = onImageSave,
                                )
                            }
                        }
                    }
                }
            }
        }
        // Both sides of the transition share the root, not the readable column or Scaffold insets.
        activeImage?.let { origin ->
            CommentImagePreview(origin, onClosed = { activeImage = null }, onSave = onImageSave, modifier = Modifier.matchParentSize())
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CommentSortTab(selected: Boolean, label: String, total: Int, enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Tab(selected = selected, onClick = onClick, enabled = enabled) {
        FlowRow(
            modifier = Modifier.heightIn(min = 48.dp).padding(horizontal = 6.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.Center,
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, style = MaterialTheme.typography.titleSmall)
            Badge(
                containerColor = if (selected) colors.secondaryContainer else colors.surfaceContainerHigh,
                contentColor = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant,
            ) { Text(total.toString()) }
        }
    }
}
