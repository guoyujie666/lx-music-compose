package cn.guoyujie666.music.compose.ui.comment

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import cn.guoyujie666.music.compose.ui.theme.AppAlertDialog as AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import cn.guoyujie666.music.compose.core.model.PlayerMusicInfo
import cn.guoyujie666.music.compose.ui.home.viewmodel.PlayerViewModel
import cn.guoyujie666.music.compose.ui.i18n.t
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun CommentScreen(
    musicInfo: PlayerMusicInfo? = null,
    onBack: () -> Unit = {},
    modifier: Modifier = Modifier,
    playerViewModel: PlayerViewModel = hiltViewModel()
) {
    val scope = rememberCoroutineScope()
    val comments by playerViewModel.comments.collectAsStateWithLifecycle()
    val current by playerViewModel.currentMusicInfo.collectAsStateWithLifecycle()
    val song = current?.musicInfo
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

    CommentPage(
        song = song,
        subtitle = listOfNotNull(song?.name ?: musicInfo?.name, song?.singer ?: musicInfo?.singer)
            .filter(String::isNotBlank).joinToString(" · "),
        comments = comments,
        onBack = onBack,
        onRefresh = { playerViewModel.fetchComments() },
        onLoadMore = playerViewModel::loadMoreComments,
        onRetry = playerViewModel::retryComments,
        onImageSave = onImageSave,
        modifier = modifier,
    )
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
