package cn.guoyujie666.music.compose.wearsync

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings

private fun isXiaomiDevice() = listOf(Build.MANUFACTURER, Build.BRAND)
    .any { it.equals("xiaomi", true) || it.equals("redmi", true) || it.equals("poco", true) }

private fun systemDeviceName(context: Context): String? = firstLanName(listOf(
    { Settings.Global.getString(context.contentResolver, "device_name") },
    { Settings.Secure.getString(context.contentResolver, "device_name") },
    { Settings.System.getString(context.contentResolver, "device_name") },
))

private fun legacyBluetoothName(context: Context): String? = firstLanName(listOf(
    { Settings.Secure.getString(context.contentResolver, "bluetooth_name") },
    { Settings.Global.getString(context.contentResolver, "bluetooth_name") },
))

@SuppressLint("MissingPermission")
private fun adapterDeviceName(context: Context): String? {
    val permission = if (Build.VERSION.SDK_INT >= 31) Manifest.permission.BLUETOOTH_CONNECT
        else Manifest.permission.BLUETOOTH
    if (context.checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) return null
    return runCatching {
        context.getSystemService(BluetoothManager::class.java)?.adapter?.name
    }.getOrNull()
}

/** HyperOS keeps the user-edited nickname in bluetooth_name, not global/device_name.
 * On recent Android direct access to that setting is restricted, so use the public
 * local adapter API after the user grants Nearby devices permission. No BT scan or
 * connection is performed and Bluetooth is never enabled by this code.
 */
fun readLanDeviceName(context: Context, fallback: String): String = choosePlatformLanName(
    isXiaomiDevice(), Build.MODEL,
    { systemDeviceName(context) },
    { firstLanName(listOf({ legacyBluetoothName(context) }, { adapterDeviceName(context) })) },
    fallback,
)

internal fun choosePlatformLanName(
    preferBluetooth: Boolean,
    model: String?,
    systemName: () -> String?,
    bluetoothName: () -> String?,
    fallback: String,
): String {
    val system = cleanLanDeviceName(runCatching(systemName).getOrNull())
    // AOSP uses the global name. Prefer the Bluetooth nickname on HyperOS, or if
    // the standard name is unavailable/just the default model.
    val useBluetooth = preferBluetooth || system == null || system.equals(model, ignoreCase = true)
    return chooseLanDeviceName(
        if (useBluetooth) listOf(bluetoothName, { system }, { model })
        else listOf({ system }, { model }),
        fallback,
    )
}

/** Optional permission; declining must not stop Wi-Fi discovery or pairing. */
fun needsLanDeviceNamePermission(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < 31 ||
        !context.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH) ||
        context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED) return false
    val standard = systemDeviceName(context)
    return (isXiaomiDevice() || standard == null || standard.equals(Build.MODEL, true)) &&
        legacyBluetoothName(context) == null
}

/** Prompt at most once automatically, and only on the LAN pairing page. */
fun markFirstLanDeviceNamePermissionRequest(context: Context): Boolean {
    if (!needsLanDeviceNamePermission(context)) return false
    val prefs = context.getSharedPreferences("lan_device_name_permission", Context.MODE_PRIVATE)
    if (prefs.getBoolean("requested", false)) return false
    prefs.edit().putBoolean("requested", true).apply()
    return true
}

internal fun cleanLanDeviceName(value: String?): String? {
    val trimmed = value?.filterNot { it.isISOControl() }?.trim()?.takeIf { it.isNotBlank() } ?: return null
    if (trimmed.equals("unknown", ignoreCase = true) || trimmed.equals("null", ignoreCase = true)) return null
    // The wire protocol limits names to 128 UTF-16 code units.
    return trimmed.take(128).let { if (it.lastOrNull()?.isHighSurrogate() == true) it.dropLast(1) else it }
}

/** Keep permission failures or absent OEM settings from preventing LAN discovery. */
private fun firstLanName(sources: List<() -> String?>): String? =
    sources.firstNotNullOfOrNull { source -> cleanLanDeviceName(runCatching { source() }.getOrNull()) }

internal fun chooseLanDeviceName(sources: List<() -> String?>, fallback: String): String =
    firstLanName(sources) ?: cleanLanDeviceName(fallback) ?: "LX Music"

internal fun limitNameUtf8(name: String, maxBytes: Int): String {
    var result = name
    while (result.toByteArray(Charsets.UTF_8).size > maxBytes) {
        result = result.dropLast(if (result.last().isLowSurrogate() && result.length > 1 &&
            result[result.lastIndex - 1].isHighSurrogate()) 2 else 1)
    }
    return result
}
