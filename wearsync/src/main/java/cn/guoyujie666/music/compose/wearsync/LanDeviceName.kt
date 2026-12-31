package cn.guoyujie666.music.compose.wearsync

import android.content.Context
import android.os.Build
import android.provider.Settings

/** System-facing name, never Build.DEVICE (the internal hardware codename). */
fun readLanDeviceName(context: Context, fallback: String): String = chooseLanDeviceName(
    listOf(
        { Settings.Global.getString(context.contentResolver, "device_name") },
        { Settings.Secure.getString(context.contentResolver, "device_name") },
        // Some older/vendor Wear builds expose only their local Bluetooth name.
        { Settings.Secure.getString(context.contentResolver, "bluetooth_name") },
        { Settings.Global.getString(context.contentResolver, "bluetooth_name") },
        { Build.MODEL },
    ),
    fallback,
)

internal fun cleanLanDeviceName(value: String?): String? {
    val trimmed = value?.filterNot { it.isISOControl() }?.trim()?.takeIf { it.isNotBlank() } ?: return null
    if (trimmed.equals("unknown", ignoreCase = true) || trimmed.equals("null", ignoreCase = true)) return null
    // The wire protocol limits names to 128 UTF-16 code units.
    return trimmed.take(128).let { if (it.lastOrNull()?.isHighSurrogate() == true) it.dropLast(1) else it }
}

/** Keep permission failures or absent OEM settings from preventing LAN discovery. */
internal fun chooseLanDeviceName(sources: List<() -> String?>, fallback: String): String =
    sources.firstNotNullOfOrNull { source -> cleanLanDeviceName(runCatching { source() }.getOrNull()) }
        ?: cleanLanDeviceName(fallback) ?: "LX Music"

internal fun limitNameUtf8(name: String, maxBytes: Int): String {
    var result = name
    while (result.toByteArray(Charsets.UTF_8).size > maxBytes) {
        result = result.dropLast(if (result.last().isLowSurrogate() && result.length > 1 &&
            result[result.lastIndex - 1].isHighSurrogate()) 2 else 1)
    }
    return result
}
