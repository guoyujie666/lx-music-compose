package cn.guoyujie666.music.compose.ui.comment

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import cn.guoyujie666.music.compose.core.model.PlayerMusicInfo
import cn.guoyujie666.music.compose.core.music.CommentItem
import cn.guoyujie666.music.compose.core.music.CommentPageState
import cn.guoyujie666.music.compose.core.music.CommentSort
import cn.guoyujie666.music.compose.ui.home.viewmodel.PlayerViewModel
import cn.guoyujie666.music.compose.ui.i18n.t
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommentScreen(
    musicInfo: PlayerMusicInfo? = null,
    onBack: () -> Unit = {},
    modifier: Modifier = Modifier,
    playerViewModel: PlayerViewModel = hiltViewModel()
) {
    val pagerState = rememberPagerState(pageCount = { 2 })
    val scope = rememberCoroutineScope()
    val comments by playerViewModel.comments.collectAsState()
    val current by playerViewModel.currentMusicInfo.collectAsState()
    val song = current?.musicInfo
    var activeImage by remember { mutableStateOf<CommentImageOrigin?>(null) }
    val context = LocalContext.current
    var savePrompt by remember { mutableStateOf<String?>(null) }
    var permissionPending by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val savedMessage = t("comment_image_saved")
    val failureMessage = t("comment_image_save_failed")
    val permissionMessage = t("comment_image_permission_denied")

    fun save(url: String) {
        if (saving) return
        saving = true
        scope.launch {
            try {
                saveCommentImage(context.applicationContext, url)
                Toast.makeText(context, savedMessage, Toast.LENGTH_SHORT).show()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                Toast.makeText(context, failureMessage, Toast.LENGTH_SHORT).show()
            } finally {
                saving = false
            }
        }
    }

    val legacyPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val url = permissionPending
        permissionPending = null
        if (url != null && granted) save(url)
        else if (url != null) Toast.makeText(context, permissionMessage, Toast.LENGTH_SHORT).show()
    }
    val onImageSave: (String) -> Unit = { if (!saving && permissionPending == null) savePrompt = it }

    LaunchedEffect(song?.source, song?.id, song?.meta?.songId) {
        playerViewModel.fetchComments()
    }

    Box(modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).then(
                if (activeImage != null) Modifier.semantics { hideFromAccessibility() } else Modifier
            )
        ) {
            TopAppBar(
                title = {
                    Column {
                        Text(t("comments"), style = MaterialTheme.typography.titleMedium)
                        val title = comments.musicInfo?.name ?: musicInfo?.name
                        val singer = comments.musicInfo?.singer ?: musicInfo?.singer.orEmpty()
                        if (title != null) Text(
                            "$title - $singer", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = {
                    IconButton(onClick = { playerViewModel.fetchComments() }, enabled = song != null) {
                        Icon(Icons.Default.Refresh, t("refresh"))
                    }
                }
            )
            TabRow(selectedTabIndex = pagerState.currentPage) {
                listOf(t("hot") to comments.hot.total, t("new") to comments.newest.total).forEachIndexed { index, (label, total) ->
                    Tab(
                        selected = pagerState.currentPage == index,
                        onClick = { scope.launch { pagerState.animateScrollToPage(index) } },
                        text = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(label)
                                Spacer(Modifier.width(4.dp))
                                Badge { Text(total.toString()) }
                            }
                        }
                    )
                }
            }
            if (song == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(t("comment_no_song"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                HorizontalPager(
                    state = pagerState, modifier = Modifier.fillMaxSize(), userScrollEnabled = activeImage == null
                ) { page ->
                    val sort = if (page == 0) CommentSort.HOT else CommentSort.NEW
                    key(song.source, song.id) {
                        CommentList(
                            state = comments.page(sort),
                            onLoadMore = { playerViewModel.loadMoreComments(sort) },
                            onRetry = { playerViewModel.retryComments(sort) },
                            activeImage = activeImage,
                            onImageOpen = { activeImage = it },
                            onImageSave = onImageSave
                        )
                    }
                }
            }
        }
        activeImage?.let { preview ->
            CommentImagePreview(
                preview, onClosed = { activeImage = null }, onSave = onImageSave, modifier = Modifier.matchParentSize()
            )
        }
    }
    savePrompt?.let { url ->
        AlertDialog(
            onDismissRequest = { savePrompt = null },
            title = { Text(t("comment_image_save")) },
            confirmButton = {
                TextButton(onClick = {
                    savePrompt = null
                    val permission = Manifest.permission.WRITE_EXTERNAL_STORAGE
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
                        ContextCompat.checkSelfPermission(context, permission) != PackageManager.PERMISSION_GRANTED
                    ) {
                        permissionPending = url
                        legacyPermission.launch(permission)
                    } else save(url)
                }) { Text(t("comment_image_save_action")) }
            },
            dismissButton = { TextButton(onClick = { savePrompt = null }) { Text(t("cancel")) } }
        )
    }
}

@Composable
private fun CommentList(
    state: CommentPageState,
    onLoadMore: () -> Unit,
    onRetry: () -> Unit,
    activeImage: CommentImageOrigin?,
    onImageOpen: (CommentImageOrigin) -> Unit,
    onImageSave: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()
    val error = state.error
    val loadMore by rememberUpdatedState(onLoadMore)
    LaunchedEffect(listState, state.items.size, state.hasMore, state.isLoading, error) {
        if (state.isLoading || error != null || !state.hasMore) return@LaunchedEffect
        snapshotFlow {
            val layout = listState.layoutInfo
            val last = layout.visibleItemsInfo.lastOrNull()?.index ?: -1
            last >= 0 && last >= layout.totalItemsCount - 3
        }.distinctUntilChanged().collect { nearEnd -> if (nearEnd) loadMore() }
    }
    LazyColumn(state = listState, modifier = modifier.fillMaxSize(), userScrollEnabled = activeImage == null) {
        if (state.items.isEmpty() && state.loaded && error == null) {
            item { Text(t("no_comments"), style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(32.dp)) }
        }
        items(state.items, key = { it.id.ifBlank { "${it.userId}:${it.userName}:${it.timestamp}:${it.content}" } }) { comment ->
            CommentItemView(comment, activeImage, onImageOpen, onImageSave)
            HorizontalDivider()
        }
        item {
            Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                when {
                    state.isLoading -> {
                        CircularProgressIndicator(Modifier.size(24.dp))
                        Spacer(Modifier.height(8.dp))
                        Text(t("loading"), style = MaterialTheme.typography.bodySmall)
                    }
                    error != null -> {
                        Text(error, color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = onRetry) { Text(t("retry")) }
                    }
                    state.hasMore -> TextButton(onClick = onLoadMore) { Text(t("load_more_comments")) }
                }
            }
        }
    }
}

@Composable
private fun CommentItemView(
    comment: CommentItem, activeImage: CommentImageOrigin?,
    onImageOpen: (CommentImageOrigin) -> Unit, onImageSave: (String) -> Unit
) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        CommentAvatar(comment, size = 40.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row {
                Text(comment.userName, style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                Text(comment.time, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(4.dp))
            Text(comment.content, style = MaterialTheme.typography.bodyMedium)
            CommentImages(comment.images, activeImage, onImageOpen, onImageSave)
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.ThumbUp, "Like", Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(4.dp))
                Text(comment.likes.toString(), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                val location = comment.location
                if (!location.isNullOrBlank()) {
                    Spacer(Modifier.width(12.dp))
                    Text(location, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (comment.replies.isNotEmpty()) {
                Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    comment.replies.forEachIndexed { index, reply ->
                        key(reply.id, index) { CommentReply(reply, activeImage, onImageOpen, onImageSave) }
                    }
                }
            }
        }
    }
}

@Composable
private fun CommentReply(
    reply: CommentItem, activeImage: CommentImageOrigin?,
    onImageOpen: (CommentImageOrigin) -> Unit, onImageSave: (String) -> Unit
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        CommentAvatar(reply, size = 24.dp)
        Column(Modifier.weight(1f)) {
            Text(
                reply.userName, style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(reply.content, style = MaterialTheme.typography.bodyMedium)
            CommentImages(reply.images, activeImage, onImageOpen, onImageSave)
            val metadata = listOfNotNull(reply.time.takeIf(String::isNotBlank), reply.location?.takeIf(String::isNotBlank))
            if (metadata.isNotEmpty()) Text(
                metadata.joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp)
            )
        }
    }
}

@Composable
private fun CommentAvatar(comment: CommentItem, size: Dp) {
    Box(
        Modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center
    ) {
        Text(
            comment.userName.trim().take(1).uppercase().ifBlank { "?" },
            style = if (size < 32.dp) MaterialTheme.typography.labelSmall else MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (!comment.avatar.isNullOrBlank()) AsyncImage(
            model = comment.avatar, contentDescription = null,
            modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop
        )
    }
}
