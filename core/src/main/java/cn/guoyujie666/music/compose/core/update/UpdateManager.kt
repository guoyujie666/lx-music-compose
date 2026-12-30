package cn.guoyujie666.music.compose.core.update

import android.content.Context
import android.content.SharedPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

private const val ENABLED = "enabled"
private const val CI_CHANNEL = "ci_channel"
private const val LAST_CHECK = "last_check"
private const val LAST_FAILED = "last_failed"
private const val HOUR = 60L * 60 * 1000

/** One instance per application. All calls originate from the foreground UI on the main thread. */
@Singleton
class UpdateManager internal constructor(
    private val prefs: SharedPreferences,
    private val check: suspend (ReleaseTarget, Long, Boolean, UpdateChannel) -> ReleaseUpdate,
) {
    @Inject constructor(@ApplicationContext context: Context, checker: ReleaseChecker) : this(
        context.getSharedPreferences("release_updates", Context.MODE_PRIVATE),
        checker::check,
    )

    private val _enabled = MutableStateFlow(prefs.getBoolean(ENABLED, true))
    val enabled = _enabled.asStateFlow()
    private val _channel = MutableStateFlow(if (prefs.getBoolean(CI_CHANNEL, false)) UpdateChannel.Ci else UpdateChannel.Stable)
    val channel = _channel.asStateFlow()
    private val _available = MutableStateFlow<ReleaseUpdate.Available?>(null)
    val available = _available.asStateFlow()
    private var automatic: Job? = null

    fun setEnabled(value: Boolean) {
        prefs.edit().putBoolean(ENABLED, value).apply()
        _enabled.value = value
        if (!value) cancelAutomatic()
    }

    fun setChannel(value: UpdateChannel) {
        if (channel.value == value) return
        cancelAutomatic()
        prefs.edit().putBoolean(CI_CHANNEL, value == UpdateChannel.Ci).apply()
        _channel.value = value
        // Allow an immediate check the next time the app returns to foreground.
        prefs.edit().putLong(checkKey(LAST_CHECK, value), 0L).apply()
    }

    fun dismiss() {
        _available.value = null
    }

    private fun cancelAutomatic() {
        automatic?.cancel()
        dismiss()
    }

    fun onForeground(scope: CoroutineScope, target: ReleaseTarget, installed: Long) {
        if (!enabled.value || automatic?.isActive == true || available.value != null) return
        val selected = channel.value
        val last = prefs.getLong(checkKey(LAST_CHECK, selected), 0L)
        val interval = if (prefs.getBoolean(checkKey(LAST_FAILED, selected), false)) HOUR else 24 * HOUR
        if (last > 0 && System.currentTimeMillis() - last in 0 until interval) return

        automatic = scope.launch {
            val result = check(target, installed, false, selected)
            ensureActive()
            if (channel.value != selected) return@launch
            rememberCheck(result, selected)
            _available.value = result as? ReleaseUpdate.Available
        }
    }

    // A manual request always takes priority, including the explicit proxy retry.
    suspend fun checkManually(target: ReleaseTarget, installed: Long, proxy: Boolean): ReleaseUpdate {
        cancelAutomatic()
        val selected = channel.value
        return check(target, installed, proxy, selected).also { rememberCheck(it, selected) }
    }

    private fun checkKey(key: String, channel: UpdateChannel) =
        if (channel == UpdateChannel.Ci) "${key}_ci" else key

    private fun rememberCheck(result: ReleaseUpdate, channel: UpdateChannel) {
        prefs.edit()
            .putLong(checkKey(LAST_CHECK, channel), System.currentTimeMillis())
            .putBoolean(checkKey(LAST_FAILED, channel), result == ReleaseUpdate.Failed)
            .apply()
    }
}
