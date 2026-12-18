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
private const val LAST_CHECK = "last_check"
private const val LAST_FAILED = "last_failed"
private const val HOUR = 60L * 60 * 1000

/** One instance per application. All calls originate from the foreground UI on the main thread. */
@Singleton
class UpdateManager internal constructor(
    private val prefs: SharedPreferences,
    private val check: suspend (ReleaseTarget, Long, Boolean) -> ReleaseUpdate,
) {
    @Inject constructor(@ApplicationContext context: Context, checker: ReleaseChecker) : this(
        context.getSharedPreferences("release_updates", Context.MODE_PRIVATE),
        checker::check,
    )

    private val _enabled = MutableStateFlow(prefs.getBoolean(ENABLED, true))
    val enabled = _enabled.asStateFlow()
    private val _available = MutableStateFlow<ReleaseUpdate.Available?>(null)
    val available = _available.asStateFlow()
    private var automatic: Job? = null

    fun setEnabled(value: Boolean) {
        prefs.edit().putBoolean(ENABLED, value).apply()
        _enabled.value = value
        if (!value) cancelAutomatic()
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
        val last = prefs.getLong(LAST_CHECK, 0L)
        val interval = if (prefs.getBoolean(LAST_FAILED, false)) HOUR else 24 * HOUR
        if (last > 0 && System.currentTimeMillis() - last in 0 until interval) return

        automatic = scope.launch {
            val result = check(target, installed, false)
            ensureActive()
            rememberCheck(result)
            _available.value = result as? ReleaseUpdate.Available
        }
    }

    // A manual request always takes priority, including the explicit proxy retry.
    suspend fun checkManually(target: ReleaseTarget, installed: Long, proxy: Boolean): ReleaseUpdate {
        cancelAutomatic()
        return check(target, installed, proxy).also { rememberCheck(it) }
    }

    private fun rememberCheck(result: ReleaseUpdate) {
        prefs.edit()
            .putLong(LAST_CHECK, System.currentTimeMillis())
            .putBoolean(LAST_FAILED, result == ReleaseUpdate.Failed)
            .apply()
    }
}
