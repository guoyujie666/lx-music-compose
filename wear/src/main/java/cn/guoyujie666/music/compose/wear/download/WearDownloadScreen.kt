package cn.guoyujie666.music.compose.wear.download

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.itemsIndexed
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.Card
import androidx.wear.compose.material3.CardDefaults
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.FilledTonalIconButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ListHeaderDefaults
import androidx.wear.compose.material3.ListSubHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.RadioButton
import androidx.wear.compose.material3.RevealValue
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.SwitchButton
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import androidx.wear.compose.material3.rememberRevealState
import cn.guoyujie666.music.compose.core.model.DownloadTaskStatuses
import cn.guoyujie666.music.compose.core.model.KnownQualities
import cn.guoyujie666.music.compose.core.model.Quality
import cn.guoyujie666.music.compose.wear.CaptureAwareScrollIndicator
import cn.guoyujie666.music.compose.wear.WearSwipeToReveal
import cn.guoyujie666.music.compose.wear.WearDialog
import cn.guoyujie666.music.compose.wear.R
import cn.guoyujie666.music.compose.wear.WearTrackRow
import cn.guoyujie666.music.compose.wear.WearLocalAudioSource
import cn.guoyujie666.music.compose.wear.rememberWearLocalQuality
import android.net.Uri
import java.io.File
import cn.guoyujie666.music.compose.wear.scrollLongTitle
import cn.guoyujie666.music.compose.wear.library.WearConfirmDialogContent
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

internal fun qualityLabelRes(quality: Quality): Int = when (quality) {
    KnownQualities._128K -> R.string.quality_128k
    KnownQualities._192K -> R.string.quality_192k
    KnownQualities._320K -> R.string.quality_320k
    KnownQualities.FLAC -> R.string.quality_flac
    KnownQualities.FLAC_24BIT -> R.string.quality_flac24bit
    else -> R.string.quality_128k
}

internal val wearDownloadQualityOptions = cn.guoyujie666.music.compose.core.player.playbackQualityOptions

// Wear M3's default track uses surfaceContainer, which is also the download card's
// background. Some renderers also lose its stroked lines but still show the end dot.
// Keep the native dimensions, round ends and stop dot using filled primitives instead.
@Composable
internal fun WearDownloadProgressIndicator(progress: Float?, modifier: Modifier = Modifier) {
    val fraction = progress?.let { if (it.isFinite()) it.coerceIn(0f, 1f) else 0f }
    // Unknown-length transfers have a travelling segment, not a guessed percentage.
    // Keep animation state out of recomposition by reading it only during draw.
    val phase = if (fraction == null) {
        rememberInfiniteTransition(label = "download-progress").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(1000, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "download-progress-offset",
        )
    } else null
    val indicator = MaterialTheme.colorScheme.primary
    val track = indicator.copy(alpha = .24f)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val semantics = if (fraction == null) Modifier.progressSemantics()
        else Modifier.progressSemantics(fraction)
    Canvas(modifier.height(12.dp).padding(horizontal = 2.dp).then(semantics)) {
        if (size.width <= 0f || size.height <= 0f) return@Canvas
        val stroke = minOf(size.height, size.width)
        val top = (size.height - stroke) / 2f
        val trackRadius = CornerRadius(stroke / 2f, stroke / 2f)
        drawRoundRect(
            color = track,
            topLeft = Offset(0f, top),
            size = Size(size.width, stroke),
            cornerRadius = trackRadius,
        )
        if (fraction == null) {
            val segment = (size.width * .30f).coerceIn(stroke, size.width)
            val start = ((size.width - segment) * checkNotNull(phase).value)
                .coerceIn(0f, size.width - segment)
            drawRoundRect(
                color = indicator,
                topLeft = Offset(if (rtl) size.width - segment - start else start, top),
                size = Size(segment, stroke),
                cornerRadius = trackRadius,
            )
            return@Canvas
        }
        val filled = if (fraction > 0f) stroke + (size.width - stroke) * fraction else 0f
        if (filled > 0f) {
            drawRoundRect(
                color = indicator,
                topLeft = Offset(if (rtl) size.width - filled else 0f, top),
                size = Size(filled, stroke),
                cornerRadius = trackRadius,
            )
        }
        val dotRadius = minOf(2.dp.toPx(), stroke / 2f)
        val dotMargin = 4.dp.toPx()
        val dotCenter = size.width - dotRadius - dotMargin
        val dotScale = ((dotCenter - dotRadius - filled) / dotMargin).coerceIn(0f, 1f)
        if (dotScale > 0f) {
            drawCircle(
                color = indicator.copy(alpha = indicator.alpha * dotScale),
                radius = dotRadius * dotScale,
                center = Offset(if (rtl) size.width - dotCenter else dotCenter, size.height / 2f),
            )
        }
    }
}

@Composable
internal fun WearDownloadScreen(
    uiState: WearDownloadUiState,
    currentMediaId: String?,
    isPlaying: Boolean,
    onOpenPolicy: () -> Unit,
    onCancelTask: (String) -> Unit,
    onClearCompleted: () -> Unit,
    onPlayDownloaded: (List<WearDownloadedFile>, Int) -> Unit,
    onDeleteDownloaded: (String) -> Unit,
) {
    val state = rememberTransformingLazyColumnState()
    val spec = rememberTransformationSpec()
    val scope = rememberCoroutineScope()
    var pendingDelete by remember { mutableStateOf<WearDownloadedFile?>(null) }

    ScreenScaffold(
        modifier = Modifier.testTag("wear-downloads"),
        scrollState = state,
        scrollIndicator = { CaptureAwareScrollIndicator(state) },
    ) { padding ->
        TransformingLazyColumn(
            state = state,
            contentPadding = padding,
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            item {
                ListHeader(
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ListHeaderDefaults.minimumTopListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                ) { Text(stringResource(R.string.downloads_title)) }
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    FilledTonalButton(
                        onClick = onOpenPolicy,
                        modifier = Modifier.weight(1f),
                        transformation = SurfaceTransformation(spec),
                        icon = { Icon(Icons.Rounded.Tune, contentDescription = null) },
                        label = { Text(stringResource(R.string.download_policy_title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        secondaryLabel = {
                            val qualityName = stringResource(qualityLabelRes(uiState.policy.quality))
                            Text(
                                buildString {
                                    append(qualityName)
                                    if (uiState.policy.wifiOnly) append(" · Wi-Fi")
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                    if (uiState.tasks.any { it.status == DownloadTaskStatuses.COMPLETED || it.status == DownloadTaskStatuses.ERROR }) {
                        FilledTonalIconButton(
                            onClick = onClearCompleted,
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(Icons.Rounded.DeleteSweep, contentDescription = stringResource(R.string.download_clear_done))
                        }
                    }
                }
            }
            if (uiState.tasks.isEmpty() && uiState.downloadedFiles.isEmpty()) {
                item {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = null,
                            modifier = Modifier.size(22.dp),
                            tint = MaterialTheme.colorScheme.primaryDim,
                        )
                        Text(
                            text = stringResource(R.string.download_empty),
                            style = MaterialTheme.typography.titleSmall,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            text = stringResource(R.string.download_empty_hint),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
            if (uiState.tasks.isNotEmpty()) {
                item {
                    ListSubHeader(
                        modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                    ) { Text(stringResource(R.string.download_queue_section)) }
                }
                items(uiState.tasks, key = { it.id }) { task ->
                    val statusLabel = when (task.status) {
                        DownloadTaskStatuses.RUN -> stringResource(
                            R.string.download_status_running,
                            (task.progress * 100f).roundToInt().coerceIn(0, 100),
                        )
                        DownloadTaskStatuses.PAUSE -> stringResource(R.string.download_status_paused)
                        DownloadTaskStatuses.COMPLETED -> stringResource(R.string.download_status_completed)
                        DownloadTaskStatuses.ERROR -> task.errorMessage?.takeIf(String::isNotBlank)
                            ?: stringResource(R.string.download_status_error)
                        else -> stringResource(R.string.download_status_waiting)
                    }
                    Card(
                        onClick = { onCancelTask(task.id) },
                        modifier = Modifier.fillMaxWidth()
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                            .transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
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
                                Text(
                                    text = task.song.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    modifier = Modifier.weight(1f).scrollLongTitle(),
                                )
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.action_cancel),
                                    modifier = Modifier.size(16.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                text = "$statusLabel · ${stringResource(qualityLabelRes(task.quality))}",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (task.status == DownloadTaskStatuses.ERROR) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.primary
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (task.status == DownloadTaskStatuses.RUN || task.status == DownloadTaskStatuses.WAITING) {
                                WearDownloadProgressIndicator(
                                    progress = task.progress,
                                    modifier = Modifier.fillMaxWidth().testTag("wear-download-progress-${task.id}"),
                                )
                            }
                        }
                    }
                }
            }
            if (uiState.downloadedFiles.isNotEmpty()) {
                item {
                    ListSubHeader(
                        modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                    ) {
                        Text(
                            "${stringResource(R.string.download_files_section)} · ${formatStorageBytes(uiState.totalDownloadedBytes)}",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                itemsIndexed(uiState.downloadedFiles, key = { _, file -> file.filePath }) { index, file ->
                    val revealState = rememberRevealState()
                    val isCurrent = currentMediaId == file.filePath
                    val track = file.toWearTrack().copy(
                        artist = listOf(file.artist, formatStorageBytes(file.sizeBytes))
                            .filter { it.isNotBlank() }
                            .joinToString(" · "),
                    )
                    WearSwipeToReveal(
                        revealState = revealState,
                        modifier = Modifier.fillMaxWidth()
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                            .transformedHeight(this, spec),
                        primaryAction = {
                            PrimaryActionButton(
                                onClick = {
                                    scope.launch { revealState.animateTo(RevealValue.Covered) }
                                    pendingDelete = file
                                },
                                icon = { Icon(Icons.Rounded.Delete, contentDescription = null) },
                                text = { Text(stringResource(R.string.playlist_delete), maxLines = 1) },
                            )
                        },
                        onSwipePrimaryAction = {
                            scope.launch { revealState.animateTo(RevealValue.Covered) }
                            pendingDelete = file
                        },
                    ) {
                        WearTrackRow(
                            track = track,
                            localQuality = rememberWearLocalQuality(
                                WearLocalAudioSource(
                                    Uri.fromFile(File(file.filePath)).toString(),
                                    file.sizeBytes,
                                    file.lastModifiedMs,
                                ),
                            ),
                            isCurrent = isCurrent,
                            isPlaying = isCurrent && isPlaying,
                            onClick = { onPlayDownloaded(uiState.downloadedFiles, index) },
                            transformation = SurfaceTransformation(spec),
                        )
                    }
                }
            }
        }
    }

    WearDialog(target = pendingDelete, onDismissRequest = { pendingDelete = null }) { target ->
        WearConfirmDialogContent(
            title = stringResource(R.string.playlist_delete),
            body = stringResource(R.string.download_delete_confirm, target.title),
            onDismiss = { pendingDelete = null },
            onConfirm = {
                pendingDelete = null
                onDeleteDownloaded(target.filePath)
            },
        )
    }
}

@Composable
internal fun WearDownloadPolicyScreen(
    policy: WearDownloadPolicy,
    onUpdatePolicy: ((WearDownloadPolicy) -> WearDownloadPolicy) -> Unit,
) {
    val state = rememberTransformingLazyColumnState()
    val spec = rememberTransformationSpec()

    ScreenScaffold(
        modifier = Modifier.testTag("wear-download-policy"),
        scrollState = state,
        scrollIndicator = { CaptureAwareScrollIndicator(state) },
    ) { padding ->
        TransformingLazyColumn(
            state = state,
            contentPadding = padding,
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            item {
                ListHeader(
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ListHeaderDefaults.minimumTopListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                ) { Text(stringResource(R.string.download_policy_title)) }
            }
            item {
                SwitchButton(
                    checked = policy.wifiOnly,
                    onCheckedChange = { checked -> onUpdatePolicy { it.copy(wifiOnly = checked) } },
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    label = { Text(stringResource(R.string.download_wifi_only), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
            item {
                SwitchButton(
                    checked = policy.chargingOnly,
                    onCheckedChange = { checked -> onUpdatePolicy { it.copy(chargingOnly = checked) } },
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    label = { Text(stringResource(R.string.download_charging_only), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
            item {
                SwitchButton(
                    checked = policy.embedWordLyrics,
                    onCheckedChange = { checked -> onUpdatePolicy { it.copy(embedWordLyrics = checked) } },
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    label = { Text(stringResource(R.string.download_word_lyrics), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
            item {
                ListSubHeader(
                    modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                ) { Text(stringResource(R.string.download_quality)) }
            }
            items(wearDownloadQualityOptions, key = { it }) { quality ->
                RadioButton(
                    selected = policy.quality == quality,
                    onSelect = { onUpdatePolicy { it.copy(quality = quality) } },
                    modifier = Modifier.fillMaxWidth()
                        .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding)
                        .transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    label = { Text(stringResource(qualityLabelRes(quality)), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
        }
    }
}
