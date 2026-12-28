package cn.guoyujie666.music.compose.wear

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.roundToInt

/** Unknown or malformed samples should never be shown as 0% or as a made-up percentage. */
internal fun readWatchBatteryPercent(intent: Intent?): Int? {
    if (intent?.action != Intent.ACTION_BATTERY_CHANGED) return null
    val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
    val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
    if (scale <= 0 || level !in 0..scale) return null
    return (level.toDouble() / scale * 100.0).roundToInt()
}

internal fun localizedWatchBatteryPercent(percent: Int, locale: Locale): String =
    NumberFormat.getPercentInstance(locale).apply {
        minimumFractionDigits = 0
        maximumFractionDigits = 0
    }.format(percent.coerceIn(0, 100) / 100.0)

/** Capacity is a one-shot fallback only when an OEM omits/malforms the sticky sample. */
internal fun readLocalDeviceBatteryCapacity(context: Context): Int? = runCatching {
    context.getSystemService(BatteryManager::class.java)
        ?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        ?.takeIf { it in 0..100 }
}.getOrNull()

/** Sticky broadcast and event updates on any local Android device, without polling. */
@Composable
internal fun rememberLocalDeviceBatteryPercent(): Int? {
    val context = LocalContext.current.applicationContext
    var percent by remember(context) { mutableStateOf<Int?>(null) }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                readWatchBatteryPercent(intent)?.let { percent = it }
            }
        }
        val registration = runCatching {
            // ACTION_BATTERY_CHANGED comes from the Android system UID; no exported receiver
            // or app permissions are needed. The returned sticky intent supplies the first sample.
            ContextCompat.registerReceiver(
                context, receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
        }
        val initial = readWatchBatteryPercent(registration.getOrNull())
            ?: percent ?: readLocalDeviceBatteryCapacity(context)
        if (initial != null) percent = initial
        onDispose {
            if (registration.isSuccess) runCatching { context.unregisterReceiver(receiver) }
        }
    }
    return percent
}
