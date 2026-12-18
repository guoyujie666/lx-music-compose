package cn.guoyujie666.music.compose.wear.comment

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Comment
import androidx.compose.material.icons.rounded.Photo
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.itemsIndexed
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.foundation.pager.rememberPagerState
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.Card
import androidx.wear.compose.material3.CardDefaults
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ListHeaderDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import cn.guoyujie666.music.compose.core.music.CommentItem
import cn.guoyujie666.music.compose.core.music.CommentPageState
import cn.guoyujie666.music.compose.core.music.CommentSort
import cn.guoyujie666.music.compose.core.music.SongCommentsState
import cn.guoyujie666.music.compose.wear.CaptureAwareScrollIndicator
import cn.guoyujie666.music.compose.wear.LocalWearArtworkOverride
import cn.guoyujie666.music.compose.wear.R
import cn.guoyujie666.music.compose.wear.WearEdgeButton
import cn.guoyujie666.music.compose.wear.WearHorizontalPager
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade

@Composable
internal fun WearCommentScreen(
    commentsState: SongCommentsState,
    onRefresh: (CommentSort) -> Unit,
    onLoadMore: (CommentSort) -> Unit,
    onRetry: (CommentSort) -> Unit,
    onOpenImages: (List<String>, Int) -> Unit,
    initialPage: Int = 0,
) {
    if (commentsState.musicInfo == null) {
        ScreenScaffold(modifier = Modifier.testTag("wear-comments")) { padding ->
            Column(
                modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Comment,
                    contentDescription = null,
                    modifier = Modifier.size(28.dp),
                    tint = MaterialTheme.colorScheme.primaryDim,
                )
                Text(
                    text = stringResource(R.string.comments_title),
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = stringResource(R.string.comments_no_track),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
        return
    }

    val pagerState = rememberPagerState(initialPage = initialPage, pageCount = { 2 })
    LaunchedEffect(pagerState.currentPage, commentsState.musicInfo) {
        val sort = if (pagerState.currentPage == 0) CommentSort.HOT else CommentSort.NEW
        val pageState = commentsState.page(sort)
        if (!pageState.loaded && !pageState.isLoading && pageState.error == null) {
            onLoadMore(sort)
        }
    }

    WearHorizontalPager(pagerState) { page ->
        val sort = if (page == 0) CommentSort.HOT else CommentSort.NEW
        CommentTabPage(
            sort = sort,
            pageState = commentsState.page(sort),
            onRefresh = { onRefresh(sort) },
            onLoadMore = { onLoadMore(sort) },
            onRetry = { onRetry(sort) },
            onOpenImages = onOpenImages,
        )
    }
}

@Composable
private fun CommentTabPage(
    sort: CommentSort,
    pageState: CommentPageState,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onRetry: () -> Unit,
    onOpenImages: (List<String>, Int) -> Unit,
) {
    val tabTitle = stringResource(if (sort == CommentSort.HOT) R.string.comments_hot else R.string.comments_new)

    if (pageState.error != null && pageState.items.isEmpty()) {
        ScreenScaffold(modifier = Modifier.testTag("wear-comments-${sort.name.lowercase()}")) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(start = 24.dp, end = 24.dp, bottom = 48.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
            ) {
                Text(tabTitle, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
                Text(
                    text = pageState.error!!,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            WearEdgeButton(
                onClick = onRetry,
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                Text(stringResource(R.string.retry), maxLines = 1)
            }
        }
        return
    }

    var expanded by rememberSaveable(sort) { mutableStateOf(emptyList<String>()) }
    val state = rememberTransformingLazyColumnState()
    val spec = rememberTransformationSpec()

    ScreenScaffold(
        modifier = Modifier.testTag("wear-comments-${sort.name.lowercase()}"),
        scrollState = state,
        scrollIndicator = { CaptureAwareScrollIndicator(state) },
    ) { padding ->
        TransformingLazyColumn(
            state = state,
            contentPadding = padding,
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            item {
                ListHeader(
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ListHeaderDefaults.minimumTopListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                ) {
                    val countSuffix = if (pageState.total > 0) " (${pageState.total})" else ""
                    Text("$tabTitle$countSuffix", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            when {
                pageState.isLoading && pageState.items.isEmpty() -> {
                    item {
                        CircularProgressIndicator(modifier = Modifier.padding(vertical = 18.dp).size(24.dp))
                    }
                }
                pageState.items.isEmpty() -> {
                    item {
                        Text(
                            text = stringResource(R.string.comments_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp),
                        )
                    }
                    item {
                        FilledTonalButton(
                            onClick = onRefresh,
                            modifier = Modifier.fillMaxWidth()
                                .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                                .transformedHeight(this, spec),
                            transformation = SurfaceTransformation(spec),
                            icon = { Icon(Icons.Rounded.Refresh, contentDescription = null) },
                            label = { Text(stringResource(R.string.refresh_library), maxLines = 1) },
                        )
                    }
                }
                else -> {
                    pageState.items.forEach { comment ->
                        val id = comment.id.ifBlank { "${comment.userName}_${comment.time}_${comment.content.hashCode()}" }
                        val showReplies = id in expanded
                        item(key = "comment:$id") {
                            WearCommentCard(
                                comment = comment,
                                transformation = SurfaceTransformation(spec),
                                onOpenImages = onOpenImages,
                                repliesExpanded = showReplies,
                                onToggleReplies = {
                                    expanded = if (showReplies) expanded - id else expanded + id
                                },
                                modifier = Modifier.transformedHeight(this, spec),
                            )
                        }
                        // Separate lazy items keep long threads scrollable on a small display.
                        if (showReplies) {
                            itemsIndexed(comment.replies, key = { index, _ -> "reply:$index:$id" }) { _, reply ->
                                WearCommentCard(
                                    comment = reply,
                                    transformation = SurfaceTransformation(spec),
                                    onOpenImages = onOpenImages,
                                    isReply = true,
                                    modifier = Modifier.padding(start = 10.dp).transformedHeight(this, spec),
                                )
                            }
                        }
                    }
                    if (pageState.hasMore) {
                        item {
                            FilledTonalButton(
                                onClick = onLoadMore,
                                enabled = !pageState.isLoading,
                                modifier = Modifier.fillMaxWidth()
                                    .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                                    .transformedHeight(this, spec),
                                transformation = SurfaceTransformation(spec),
                                label = {
                                    Text(
                                        stringResource(if (pageState.isLoading) R.string.loading else R.string.load_more),
                                        maxLines = 1,
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WearCommentCard(
    comment: CommentItem,
    transformation: SurfaceTransformation,
    onOpenImages: (List<String>, Int) -> Unit,
    modifier: Modifier = Modifier,
    isReply: Boolean = false,
    repliesExpanded: Boolean = false,
    onToggleReplies: () -> Unit = {},
) {
    Card(
        onClick = { if (!isReply && comment.replies.isNotEmpty()) onToggleReplies() },
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (isReply) {
                MaterialTheme.colorScheme.surfaceContainerHigh
            } else {
                MaterialTheme.colorScheme.surfaceContainer
            },
        ),
        transformation = transformation,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (isReply) CommentAvatar(comment)
                Text(
                    text = comment.userName.ifBlank { "User" },
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (comment.likes > 0) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ThumbUp,
                            contentDescription = null,
                            modifier = Modifier.size(11.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = formatLikes(comment.likes),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            val metaLine = listOfNotNull(
                comment.time.takeIf(String::isNotBlank),
                comment.location?.trim()?.takeIf(String::isNotBlank),
            ).joinToString(" · ")
            if (metaLine.isNotEmpty()) {
                Text(
                    text = metaLine,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                    maxLines = if (isReply) 2 else 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (comment.content.isNotBlank()) {
                Text(
                    text = comment.content,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            if (comment.images.isNotEmpty()) {
                CommentImageGrid(
                    images = comment.images,
                    onImageClick = { idx -> onOpenImages(comment.images, idx) },
                )
            }

            if (!isReply && comment.replies.isNotEmpty()) {
                Text(
                    text = stringResource(
                        if (repliesExpanded) R.string.comments_replies_collapse else R.string.comments_replies_expand,
                        comment.replies.size,
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primaryDim,
                )
            }
        }
    }
}

@Composable
private fun CommentAvatar(comment: CommentItem) {
    Box(
        modifier = Modifier.padding(end = 5.dp).size(20.dp).clip(CircleShape)
            .background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        val name = comment.userName.trim()
        Text(
            text = if (name.isEmpty()) "?" else name.substring(0, name.offsetByCodePoints(0, 1)),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
        )
        if (!comment.avatar.isNullOrBlank()) {
            AsyncImage(
                model = comment.avatar,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        }
    }
}

@Composable
private fun CommentImageGrid(
    images: List<String>,
    onImageClick: (Int) -> Unit,
) {
    val context = LocalContext.current
    val overrideProvider = LocalWearArtworkOverride.current
    FlowRow(
        maxItemsInEachRow = 3,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        images.forEachIndexed { index, url ->
            val overrideBmp = overrideProvider(url)
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .clickable { onImageClick(index) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Photo,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (overrideBmp != null) {
                    Image(
                        bitmap = overrideBmp,
                        contentDescription = stringResource(R.string.comment_image_preview),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    AsyncImage(
                        model = remember(context, url) {
                            ImageRequest.Builder(context)
                                .data(url)
                                .size(160)
                                .crossfade(true)
                                .build()
                        },
                        contentDescription = stringResource(R.string.comment_image_preview),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }
}

private fun formatLikes(likes: Int): String = when {
    likes >= 10_000 -> "%.1f万".format(likes / 10_000.0)
    else -> likes.toString()
}
