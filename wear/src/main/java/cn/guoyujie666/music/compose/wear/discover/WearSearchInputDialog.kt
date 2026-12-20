package cn.guoyujie666.music.compose.wear.discover

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.material3.AlertDialogContent
import androidx.wear.compose.material3.FilledIconButton
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.TextButton
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import cn.guoyujie666.music.compose.wear.R
import cn.guoyujie666.music.compose.wear.WearDialog
import kotlinx.coroutines.delay

private const val MAX_SUGGESTIONS = 5

internal fun WearSearchUiState.suggestionsFor(term: String, online: List<String>): List<String> {
    val query = term.trim()
    if (query.isEmpty()) return emptyList()
    val local = (history + hotKeywords).filter { it.contains(query, ignoreCase = true) }
    return (local + online).asSequence()
        .map(String::trim)
        .filter { it.isNotEmpty() && !it.equals(query, ignoreCase = true) }
        .distinctBy { it.lowercase() }
        .take(MAX_SUGGESTIONS)
        .toList()
}

@Composable
internal fun WearSearchInputDialog(
    uiState: WearSearchUiState,
    fetchSuggestions: suspend (String, String) -> List<String>,
    onDismiss: () -> Unit,
    onSearch: (String) -> Unit,
    visible: Boolean = true,
) {
    WearDialog(visible = visible, onDismissRequest = onDismiss) {
        val field = rememberTextFieldState(initialText = uiState.query)
        val query = field.text.toString().trim()
        val focus = remember { FocusRequester() }
        var requestedFocus by remember { mutableStateOf(false) }
        // Drafts and their requests belong only to this editor, never to the submitted search.
        var online by remember(query, uiState.source) { mutableStateOf(emptyList<String>()) }
        val candidates = uiState.suggestionsFor(query, online)
        LaunchedEffect(visible, query, uiState.source) {
            if (!visible || query.isEmpty() || candidates.size == MAX_SUGGESTIONS) return@LaunchedEffect
            delay(250)
            online = fetchSuggestions(uiState.source, query)
        }

        AlertDialogContent(
            title = { Text(stringResource(R.string.search_title)) },
            transformationSpec = rememberTransformationSpec(),
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicTextField(
                        state = field,
                        modifier = Modifier.weight(1f).focusRequester(focus),
                        lineLimits = TextFieldLineLimits.SingleLine,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        onKeyboardAction = {
                            field.text.toString().trim().takeIf { it.isNotEmpty() }?.let(onSearch)
                        },
                        decorator = { inner ->
                            Box(
                                Modifier.fillMaxWidth()
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(16.dp))
                                    .padding(horizontal = 10.dp, vertical = 12.dp),
                                contentAlignment = Alignment.CenterStart,
                            ) {
                                if (field.text.isEmpty()) {
                                    Text(
                                        stringResource(R.string.search_hint),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                inner()
                            }
                        },
                    )
                    FilledIconButton(
                        onClick = { onSearch(query) },
                        enabled = query.isNotEmpty(),
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(Icons.Rounded.Search, contentDescription = stringResource(R.string.search_title))
                    }
                }
                LaunchedEffect(focus) {
                    if (!requestedFocus) {
                        focus.requestFocus()
                        requestedFocus = true
                    }
                }
            }
            items(candidates, key = { it }) { word ->
                FilledTonalButton(
                    onClick = { onSearch(word) },
                    modifier = Modifier.fillMaxWidth(),
                    icon = {
                        Icon(
                            if (word in uiState.history) Icons.Rounded.History else Icons.Rounded.Search,
                            contentDescription = null,
                        )
                    },
                    label = { Text(word, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                )
            }
            item {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
            }
        }
    }
}
