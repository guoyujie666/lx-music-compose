package cn.guoyujie666.music.compose.wear

import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.itemsIndexed
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.*
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import cn.guoyujie666.music.compose.core.R as CoreR
import cn.guoyujie666.music.compose.core.diagnostics.CrashActivity
import cn.guoyujie666.music.compose.core.diagnostics.CrashPage
import cn.guoyujie666.music.compose.wear.library.WearConfirmDialog

internal fun CrashActivity.showWearCrashPage() {
    enableEdgeToEdge()
    setContent {
        val state by page.collectAsState()
        WearMusicScaffold {
            WearCrashPage(state, ::copyReport, ::selectReport, ::clearReports, ::finishAndRemoveTask)
        }
    }
}

@Composable
internal fun WearCrashPage(
    page: CrashPage,
    copy: () -> Unit,
    select: (Int) -> Unit,
    clear: () -> Unit,
    close: () -> Unit,
) = key(page.index, page.count) {
    val state = rememberTransformingLazyColumnState()
    val spec = rememberTransformationSpec()
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val details = page.details
    var showDevice by rememberSaveable { mutableStateOf(false) }
    var showTrace by rememberSaveable { mutableStateOf(false) }
    var confirm by rememberSaveable { mutableStateOf(false) }

    WearConfirmDialog(
        visible = confirm,
        title = stringResource(CoreR.string.crash_clear),
        body = stringResource(CoreR.string.crash_confirm),
        onDismiss = { confirm = false },
        onConfirm = { confirm = false; clear() },
    )
    ScreenScaffold(
        scrollState = state,
        scrollIndicator = { CaptureAwareScrollIndicator(state) },
        edgeButton = {
            WearEdgeButton(onClick = close) { Text(stringResource(CoreR.string.crash_close)) }
        },
    ) { padding ->
        TransformingLazyColumn(
            state = state,
            contentPadding = padding,
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            val title = if (page.justCrashed) CoreR.string.crash_stopped else CoreR.string.crash_title
            if (details == null) {
                item {
                    ListHeader(
                        modifier = Modifier.fillMaxWidth()
                            .minimumVerticalContentPadding(ListHeaderDefaults.minimumTopListContentPadding)
                            .transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                    ) {
                        Text(stringResource(title))
                    }
                }
                item {
                    Column(Modifier.padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Rounded.CheckCircle, null, Modifier.size(32.dp), tint = colors.primary)
                        Text(stringResource(CoreR.string.crash_empty), textAlign = TextAlign.Center, style = type.bodyMedium)
                    }
                }
                return@TransformingLazyColumn
            }
            item {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 6.dp)
                        .minimumVerticalContentPadding(ListHeaderDefaults.minimumTopListContentPadding),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(stringResource(title), style = type.labelMedium, textAlign = TextAlign.Center)
                    Text(
                        details.exception, color = colors.error, style = type.labelSmall,
                        textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                    Text(details.time, style = type.bodySmall, color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
                }
            }
            item {
                Button(
                    onClick = copy,
                    modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                ) {
                    CrashActionLabel(Icons.Rounded.ContentCopy, stringResource(CoreR.string.crash_copy))
                }
            }
            if (page.count > 1) item {
                FilledTonalButton(
                    onClick = { select(page.index + 1) },
                    modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                ) {
                    CrashActionLabel(Icons.Rounded.History, stringResource(CoreR.string.crash_next, page.index + 1, page.count))
                }
            }
            if (details.message.isNotBlank()) item {
                Text(
                    details.message, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    style = type.bodySmall, textAlign = TextAlign.Center, maxLines = 4, overflow = TextOverflow.Ellipsis,
                )
            }
            if (details.fields.isNotEmpty()) {
                item {
                    FilledTonalButton(
                        onClick = { showDevice = !showDevice },
                        modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                        icon = { ExpandIcon(showDevice) },
                        label = { Text(stringResource(CoreR.string.crash_environment)) },
                    )
                }
                if (showDevice) itemsIndexed(details.fields) { _, (label, value) ->
                    Column(
                        Modifier.fillMaxWidth().background(colors.surfaceContainerLow, RoundedCornerShape(18.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(stringResource(label), style = type.labelSmall, color = colors.primary)
                        Text(value, style = type.bodySmall, textAlign = TextAlign.Center)
                    }
                }
            }
            item {
                FilledTonalButton(
                    onClick = { showTrace = !showTrace },
                    modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    icon = { ExpandIcon(showTrace) },
                    label = { Text(stringResource(CoreR.string.crash_trace)) },
                )
            }
            if (showTrace) itemsIndexed(details.stack) { _, line ->
                Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp)) {
                    Text(
                        line.text.trimStart(), style = type.bodySmall, fontFamily = FontFamily.Monospace,
                        color = if (line.highlight) colors.error else colors.onSurface,
                    )
                    line.location?.let {
                        Text(it, style = type.labelSmall, color = colors.primary, fontFamily = FontFamily.Monospace)
                    }
                }
            }
            item {
                Text(
                    stringResource(CoreR.string.crash_privacy),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    style = type.bodySmall, color = colors.onSurfaceVariant, textAlign = TextAlign.Center,
                )
            }
            item {
                FilledTonalButton(
                    onClick = { confirm = true },
                    modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    icon = { Icon(Icons.Rounded.DeleteOutline, null, tint = colors.error) },
                    label = { Text(stringResource(CoreR.string.crash_clear), color = colors.error) },
                )
            }
        }
    }
}

@Composable
private fun CrashActionLabel(icon: ImageVector, label: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(20.dp))
        Text(label, textAlign = TextAlign.Center)
    }
}

@Composable
private fun ExpandIcon(expanded: Boolean) {
    Icon(
        if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
        stringResource(if (expanded) CoreR.string.crash_collapse else CoreR.string.crash_expand),
    )
}
