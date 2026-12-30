package cn.guoyujie666.music.compose.wear.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.AlertDialogContent
import androidx.wear.compose.material3.AlertDialogDefaults
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import cn.guoyujie666.music.compose.wear.R
import cn.guoyujie666.music.compose.wear.WearDialog

@Composable
internal fun WearTextInputDialog(
    visible: Boolean,
    title: String,
    placeholder: String,
    initialText: String = "",
    allowBlank: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
    busy: Boolean = false,
    feedback: String? = null,
    validInput: (String) -> Boolean = { true },
) {
    WearDialog(visible = visible, onDismissRequest = { if (!busy) onDismiss() }) {
        val fieldState = remember(initialText) { TextFieldState(initialText) }
        val currentText = fieldState.text.toString()
        val canConfirm = !busy && (allowBlank || currentText.trim().isNotEmpty()) && validInput(currentText.trim())

        AlertDialogContent(
            title = {
                Text(
                    text = title,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            confirmButton = {
                if (!busy) AlertDialogDefaults.ConfirmButton(
                    onClick = {
                        if (canConfirm) {
                            onConfirm(currentText.trim())
                        }
                    },
                ) {
                    Icon(Icons.Rounded.Check, contentDescription = stringResource(R.string.action_confirm))
                }
            },
            dismissButton = {
                if (!busy) AlertDialogDefaults.DismissButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.action_cancel))
                }
            },
        ) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (currentText.isEmpty()) {
                        Text(
                            text = placeholder,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    BasicTextField(
                        state = fieldState,
                        enabled = !busy,
                        lineLimits = TextFieldLineLimits.SingleLine,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onSurface,
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        onKeyboardAction = {
                            if (canConfirm) onConfirm(fieldState.text.toString().trim())
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            if (busy || feedback != null) {
                item {
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (busy) {
                            CircularProgressIndicator(Modifier.size(24.dp))
                            Text(stringResource(R.string.user_api_importing), textAlign = TextAlign.Center)
                        }
                        feedback?.let { Text(it, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center) }
                    }
                }
            }
        }
    }
}

@Composable
internal fun WearConfirmDialog(
    visible: Boolean,
    title: String,
    body: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    WearDialog(visible = visible, onDismissRequest = onDismiss) {
        WearConfirmDialogContent(title, body, onDismiss, onConfirm)
    }
}

@Composable
internal fun WearConfirmDialogContent(
    title: String,
    body: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialogContent(
        title = {
            Text(
                text = title,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
        text = {
            Text(
                text = body,
                textAlign = TextAlign.Center,
            )
        },
        confirmButton = {
            AlertDialogDefaults.ConfirmButton(onClick = onConfirm) {
                Icon(Icons.Rounded.Check, contentDescription = stringResource(R.string.action_confirm))
            }
        },
        dismissButton = {
            AlertDialogDefaults.DismissButton(onClick = onDismiss) {
                Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.action_cancel))
            }
        },
    )
}
