package cn.guoyujie666.music.compose.ui.comment

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.material3.ListItemDefaults
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cn.guoyujie666.music.compose.core.music.CommentItem
import cn.guoyujie666.music.compose.core.music.CommentPageState
import cn.guoyujie666.music.compose.ui.common.AppLoadingIndicator
import cn.guoyujie666.music.compose.ui.i18n.t
import coil3.compose.AsyncImage

@Composable
internal fun CommentList(
    state: CommentPageState,
    gutter: Dp,
    prefetch: Boolean,
    onLoadMore: () -> Unit,
    onRetry: () -> Unit,
    activeImage: CommentImageOrigin?,
    onImageOpen: (CommentImageOrigin) -> Unit,
    onImageSave: (String) -> Unit,
    bottomInset: Dp = 0.dp,
) {
    val listState = rememberLazyListState()
    val loadMore by rememberUpdatedState(onLoadMore)
    LaunchedEffect(listState, prefetch, state.items.size, state.hasMore, state.isLoading, state.error) {
        if (!prefetch || !state.hasMore || state.isLoading || state.error != null) return@LaunchedEffect
        snapshotFlow {
            val layout = listState.layoutInfo
            val last = layout.visibleItemsInfo.lastOrNull()?.index ?: -1
            last >= 0 && last >= layout.totalItemsCount - 3
        }.collect { if (it) loadMore() }
    }
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = gutter, end = gutter, top = 12.dp, bottom = 12.dp + bottomInset),
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
        userScrollEnabled = activeImage == null,
    ) {
        itemsIndexed(items = state.items, key = { _, it -> it.id.ifBlank { "${it.userId}:${it.userName}:${it.timestamp}:${it.content}" } }, contentType = { _, _ -> "comment" }) { index, comment ->
            // Threads form one segmented group, like every other list in the app.
            CommentThread(comment, ListItemDefaults.segmentedShapes(index, state.items.size).shape, activeImage, onImageOpen, onImageSave)
        }
        if (state.isLoading || state.error != null || state.items.isEmpty() || state.hasMore) {
            item(contentType = "status") {
                Column(
                    modifier = (if (state.items.isEmpty()) Modifier.fillParentMaxSize() else Modifier.fillMaxWidth()).padding(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
                ) {
                    when {
                        state.isLoading || (!state.loaded && state.error == null) -> {
                            AppLoadingIndicator(modifier = Modifier.size(28.dp))
                            Text(t("loading"), style = MaterialTheme.typography.bodyMedium)
                        }
                        state.error != null -> {
                            Text(t("list_error"), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.error)
                            Text(state.error.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            FilledTonalButton(onClick = onRetry) { Text(t("retry")) }
                        }
                        state.items.isEmpty() -> CommentStatus(t("no_comments"), Icons.Rounded.ChatBubbleOutline)
                        // With prefetch on, reaching the end loads the next page by itself.
                        state.hasMore && !prefetch -> TextButton(onClick = onLoadMore) { Text(t("load_more_comments")) }
                    }
                }
            }
        }
    }
}

@Composable
internal fun CommentStatus(label: String, icon: ImageVector, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(32.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun CommentThread(comment: CommentItem, shape: Shape, activeImage: CommentImageOrigin?, onOpen: (CommentImageOrigin) -> Unit, onSave: (String) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(modifier = Modifier.fillMaxWidth(), shape = shape, color = scheme.surfaceContainer) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            CommentAuthor(comment, reply = false)
            if (comment.content.isNotBlank()) Text(comment.content, style = MaterialTheme.typography.bodyLarge)
            if (comment.images.isNotEmpty()) CommentImages(comment.images, activeImage, onOpen, onSave)
            val likeLabel = "${t("comment_likes")} ${comment.likes}"
            Row(Modifier.clearAndSetSemantics { contentDescription = likeLabel }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Icon(Icons.Rounded.ThumbUp, contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                Text(comment.likes.toString(), style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
            }
            if (comment.replies.isNotEmpty()) {
                Surface(modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = scheme.surfaceContainerHigh) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(t("comment_replies"), style = MaterialTheme.typography.labelLarge, color = scheme.primary, modifier = Modifier.semantics { heading() })
                        comment.replies.forEachIndexed { index, reply ->
                            key(index, reply.id) {
                                if (index > 0) HorizontalDivider(color = scheme.outlineVariant)
                                CommentAuthor(reply, reply = true)
                                if (reply.content.isNotBlank()) Text(reply.content, style = MaterialTheme.typography.bodyMedium)
                                if (reply.images.isNotEmpty()) CommentImages(reply.images, activeImage, onOpen, onSave)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CommentAuthor(item: CommentItem, reply: Boolean) {
    val scheme = MaterialTheme.colorScheme
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(if (reply) 30.dp else 40.dp).clip(CircleShape).background(scheme.secondaryContainer).clearAndSetSemantics {},
            contentAlignment = Alignment.Center,
        ) {
            val name = item.userName.trim()
            Text(if (name.isEmpty()) "?" else name.substring(0, name.offsetByCodePoints(0, 1)), style = MaterialTheme.typography.labelLarge, color = scheme.onSecondaryContainer)
            if (!item.avatar.isNullOrBlank()) AsyncImage(model = item.avatar, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Column(Modifier.weight(1f)) {
            Text(item.userName, style = if (reply) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium)
            val location = item.location?.trim()?.takeIf(String::isNotEmpty)
            if (item.time.isNotBlank() || location != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val style = MaterialTheme.typography.bodySmall
                    if (item.time.isNotBlank()) {
                        Text(item.time, Modifier.alignByBaseline(), style = style, color = scheme.onSurfaceVariant)
                    }
                    if (location != null) {
                        Text(location, Modifier.alignByBaseline(), style = style, color = scheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
