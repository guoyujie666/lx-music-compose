@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package cn.guoyujie666.music.compose.ui.home.tabs

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Link
import cn.guoyujie666.music.compose.ui.theme.AppAlertDialog as AlertDialog
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.guoyujie666.music.compose.ui.common.ExpressiveFormField
import cn.guoyujie666.music.compose.ui.common.SettingsBottomSheet
import cn.guoyujie666.music.compose.ui.modals.UserApiViewModel
import cn.guoyujie666.music.compose.core.userapi.UserApiUrlImportState
import cn.guoyujie666.music.compose.core.userapi.isValidUserApiImportUrl

@Composable
internal fun SettingsSourceSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val viewModel: UserApiViewModel = hiltViewModel()
    val sources by viewModel.apiList.collectAsStateWithLifecycle()
    val activeId by viewModel.activeId.collectAsStateWithLifecycle()
    val initResults by viewModel.initResults.collectAsStateWithLifecycle()
    val urlImportState by viewModel.urlImportState.collectAsStateWithLifecycle()
    var showUrlImport by rememberSaveable { mutableStateOf(false) }
    var pendingDeleteId by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(urlImportState) {
        if (urlImportState == UserApiUrlImportState.Success) {
            showUrlImport = false
            viewModel.clearUrlImportState()
        }
    }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val script = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull()
            if (!script.isNullOrBlank()) viewModel.importScript(script)
        }
    }

    SettingsBottomSheet(title = "管理自定义音源", onDismiss = onDismiss) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("自定义音源脚本可从以下地址获取：")
            val docUrl = "https://lyswhut.github.io/lx-music-doc/mobile/custom-source"
            Text(
                buildAnnotatedString {
                    withLink(LinkAnnotation.Url(docUrl, TextLinkStyles(SpanStyle(color = MaterialTheme.colorScheme.primary, textDecoration = TextDecoration.Underline)))) {
                        append(docUrl)
                    }
                },
            )
            if (sources.isEmpty()) {
                Text("暂无自定义音源，点击下方按钮导入。")
            } else {
                Column(
                    modifier = Modifier.fillMaxWidth().selectableGroup(),
                    verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
                ) {
                    sources.forEachIndexed { index, source ->
                        val isSelected = source.id == activeId
                        val status = when (initResults[source.id]) {
                            "success" -> "初始化成功"
                            "failed" -> "初始化失败"
                            else -> if (isSelected) "初始化中…" else null
                        }
                        val description = listOfNotNull(source.author.takeIf(String::isNotBlank), status).joinToString("\n")
                        val supporting: (@Composable () -> Unit)? =
                            if (description.isBlank()) null else ({ Text(description) })
                        SegmentedListItem(
                            selected = isSelected,
                            onClick = { viewModel.selectSource(source.id) },
                            shapes = ListItemDefaults.segmentedShapes(index, sources.size),
                            leadingContent = { RadioButton(selected = isSelected, onClick = null) },
                            supportingContent = supporting,
                            trailingContent = {
                                IconButton(onClick = { pendingDeleteId = source.id }) {
                                    Icon(
                                        Icons.Rounded.Delete,
                                        contentDescription = "删除 ${source.name}",
                                        tint = MaterialTheme.colorScheme.error,
                                    )
                                }
                            },
                        ) { Text("${source.name} v${source.version}") }
                    }
                }
            }
            ButtonGroup(overflowIndicator = { ButtonGroupDefaults.OverflowIndicator(it) }, modifier = Modifier.fillMaxWidth()) {
                clickableItem(onClick = {
                    viewModel.clearUrlImportState()
                    showUrlImport = true
                }, label = "从网址导入", icon = { Icon(Icons.Rounded.Link, null) }, weight = 1f)
                clickableItem(
                    onClick = { filePicker.launch(arrayOf("application/javascript", "text/javascript", "*/*")) },
                    label = "从文件导入", icon = { Icon(Icons.Rounded.FileOpen, null) }, weight = 1f,
                )
            }
        }
    }

    if (showUrlImport) {
        SourceUrlImportDialog(
            state = urlImportState,
            onImport = viewModel::importFromUrl,
            onDismiss = {
                showUrlImport = false
                viewModel.clearUrlImportState()
            },
        )
    }

    val deleting = sources.firstOrNull { it.id == pendingDeleteId }
    if (deleting != null) {
        AlertDialog(
            onDismissRequest = { pendingDeleteId = null },
            icon = { Icon(Icons.Rounded.Delete, null) },
            title = { Text("删除自定义音源") },
            text = { Text("确定删除「${deleting.name}」吗？删除后需要重新导入。") },
            confirmButton = {
                TextButton(onClick = { viewModel.removeApi(deleting.id); pendingDeleteId = null }) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { pendingDeleteId = null }) { Text("取消") } },
        )
    }
}

@Composable
internal fun SourceUrlImportDialog(
    state: UserApiUrlImportState,
    onImport: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var url by rememberSaveable { mutableStateOf("") }
    val value = url.trim()
    val valid = isValidUserApiImportUrl(value)
    val loading = state == UserApiUrlImportState.Loading
    val error = (state as? UserApiUrlImportState.Failed)?.message
    AlertDialog(
        onDismissRequest = { if (!loading) onDismiss() },
        title = { Text("从网址导入") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ExpressiveFormField(
                    value = url,
                    onValueChange = { url = it },
                    label = "音源网址",
                    placeholder = "https://…",
                    supportingText = error ?: "请输入以 https:// 或 http:// 开头的链接",
                    isError = error != null,
                    enabled = !loading,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
                if (loading) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text("正在导入音源…", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onImport(value) }, enabled = valid && !loading) {
                Text(if (error == null) "导入" else "重试")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !loading) { Text("取消") }
        },
    )
}
