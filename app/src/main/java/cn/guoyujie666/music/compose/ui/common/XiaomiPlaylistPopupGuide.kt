package cn.guoyujie666.music.compose.ui.common

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import cn.guoyujie666.music.compose.R
import cn.guoyujie666.music.compose.core.player.XiaomiBackgroundPlaylistPopup
import cn.guoyujie666.music.compose.ui.theme.AppAlertDialog

/** Only presented from the visible phone Activity, never from a media service. */
@Composable
internal fun XiaomiPlaylistPopupGuide(onDismiss: () -> Unit) {
    val context = LocalContext.current
    fun decline() {
        XiaomiBackgroundPlaylistPopup.setChoice(context, XiaomiBackgroundPlaylistPopup.Choice.DECLINED)
        onDismiss()
    }
    AppAlertDialog(
        // Back/outside dismissing the optional guide counts as a refusal only
        // on the first offer. A previously enabled choice can be retained.
        onDismissRequest = {
            if (XiaomiBackgroundPlaylistPopup.choice(context) == XiaomiBackgroundPlaylistPopup.Choice.UNASKED) decline()
            else onDismiss()
        },
        title = { Text(stringResource(R.string.media_playlist_popup_title)) },
        text = { Text(stringResource(R.string.media_playlist_popup_description)) },
        confirmButton = {
            TextButton(onClick = {
                XiaomiBackgroundPlaylistPopup.setChoice(context, XiaomiBackgroundPlaylistPopup.Choice.OPTED_IN)
                onDismiss()
                XiaomiBackgroundPlaylistPopup.openPermissionEditor(context)
            }) { Text(stringResource(R.string.media_playlist_popup_grant)) }
        },
        dismissButton = {
            TextButton(onClick = { decline() }) {
                Text(stringResource(
                    if (XiaomiBackgroundPlaylistPopup.choice(context) == XiaomiBackgroundPlaylistPopup.Choice.OPTED_IN)
                        R.string.media_playlist_popup_disable else R.string.media_playlist_popup_later
                ))
            }
        },
    )
}
