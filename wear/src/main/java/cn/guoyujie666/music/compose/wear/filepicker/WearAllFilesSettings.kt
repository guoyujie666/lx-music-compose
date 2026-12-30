package cn.guoyujie666.music.compose.wear.filepicker

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.Settings

/**
 * OEM watches may advertise the per-app settings activity but reject its launch
 * (for example, when it is not exported). Try the public global settings page
 * next, without assuming that either page is actually available.
 */
internal fun tryLaunchWearAllFilesSettings(packageName: String, launch: (Intent) -> Unit): Boolean {
    val intents = listOf(
        Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.fromParts("package", packageName, null)),
        Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION),
    )
    for (intent in intents) {
        try {
            launch(intent)
            return true
        } catch (_: ActivityNotFoundException) {
            // OEM settings activity missing.
        } catch (_: SecurityException) {
            // OEM settings activity exists but is not accessible to this app.
        }
    }
    return false
}
