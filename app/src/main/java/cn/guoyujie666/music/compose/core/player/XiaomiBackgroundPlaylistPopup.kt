package cn.guoyujie666.music.compose.core.player

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings

/**
 * Xiaomi exposes a user-controlled background-popup permission editor, not a
 * public permission query. This preference records the user's app-level choice,
 * never whether HyperOS has actually granted the permission.
 */
internal object XiaomiBackgroundPlaylistPopup {
    private const val PREFS = "media_playlist_popup"
    private const val DECISION = "user_choice"

    enum class Choice { UNASKED, OPTED_IN, DECLINED }

    internal fun isSupportedDevice(manufacturer: String = Build.MANUFACTURER, brand: String = Build.BRAND): Boolean =
        manufacturer.equals("Xiaomi", true) || brand.equals("Xiaomi", true) ||
            brand.equals("Redmi", true) || brand.equals("POCO", true)

    fun choice(context: Context): Choice =
        runCatching { Choice.valueOf(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(DECISION, Choice.UNASKED.name) ?: Choice.UNASKED.name) }.getOrDefault(Choice.UNASKED)

    fun setChoice(context: Context, choice: Choice) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(DECISION, choice.name).apply()
    }

    fun shouldOffer(context: Context): Boolean = isSupportedDevice() && choice(context) == Choice.UNASKED

    fun mayRequestBackgroundPopup(context: Context): Boolean =
        isSupportedDevice() && choice(context) == Choice.OPTED_IN

    // Xiaomi's documented permission editor; no hidden AppOps, no permission
    // grant or verification by the app. The user chooses in system settings.
    internal fun permissionEditorIntent(context: Context): Intent =
        Intent("miui.intent.action.APP_PERM_EDITOR")
            .setPackage("com.miui.securitycenter")
            .addCategory(Intent.CATEGORY_DEFAULT)
            .putExtra("extra_pkgname", context.packageName)

    internal fun appSettingsIntent(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))

    fun openPermissionEditor(context: Context) {
        if (!isSupportedDevice()) return
        try {
            context.startActivity(permissionEditorIntent(context))
        } catch (_: android.content.ActivityNotFoundException) {
            openFallback(context)
        } catch (_: SecurityException) {
            openFallback(context)
        }
    }

    private fun openFallback(context: Context) {
        try {
            context.startActivity(appSettingsIntent(context))
        } catch (_: android.content.ActivityNotFoundException) { }
        catch (_: SecurityException) { }
    }
}
