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
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.guoyujie666.music.compose.ui.common.SettingsBottomSheet
import cn.guoyujie666.music.compose.ui.modals.UserApiViewModel

@Composable
internal fun SettingsSourceSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val viewModel: UserApiViewModel = hiltViewModel()
    val sources by viewModel.apiList.collectAsStateWithLifecycle()
    val activeId by viewModel.activeId.collectAsStateWithLifecycle()
    val initResults by viewModel.initResults.collectAsStateWithLifecycle()
    var showUrlImport by rememberSaveable { mutableStateOf(false) }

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
            Text("https://lyswhut.github.io/lx-music-doc/mobile/custom-source", color = MaterialTheme.colorScheme.primary)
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
                                IconButton(onClick = { viewModel.removeApi(source.id) }) {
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
            if (showUrlImport) {
                SourceUrlForm { url ->
                    viewModel.importFromUrl(url)
                    showUrlImport = false
                }
            } else {
                FilledTonalButton(onClick = { showUrlImport = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("从网址导入")
                }
            }
            FilledTonalButton(
                onClick = { filePicker.launch(arrayOf("application/javascript", "text/javascript", "*/*")) },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("从文件导入") }
        }
    }
}

@Composable
private fun SourceUrlForm(onImport: (String) -> Unit) {
    var url by rememberSaveable { mutableStateOf("") }
    val value = url.trim()
    val parsed = value.toUri()
    val valid = !parsed.host.isNullOrBlank() && (parsed.scheme == "https" || parsed.scheme == "http")
    OutlinedTextField(
        value = url,
        onValueChange = { url = it },
        label = { Text("音源网址") },
        supportingText = { Text("请输入以 https:// 或 http:// 开头的链接") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        modifier = Modifier.fillMaxWidth(),
    )
    FilledTonalButton(onClick = { onImport(value) }, enabled = valid, modifier = Modifier.fillMaxWidth()) {
        Text("导入")
    }
}
