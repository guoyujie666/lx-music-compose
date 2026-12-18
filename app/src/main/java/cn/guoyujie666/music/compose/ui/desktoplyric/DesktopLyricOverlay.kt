package cn.guoyujie666.music.compose.ui.desktoplyric

import android.app.AppOpsManager
import android.content.ComponentCallbacks
import android.content.Context
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.input.InputManager
import android.os.Build
import android.provider.Settings
import android.util.Log
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import cn.guoyujie666.music.compose.core.player.PlayerController
import cn.guoyujie666.music.compose.core.setting.SettingsManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlin.math.roundToInt

/** Renders an authorized window; only the actual playback service manages its foreground lifetime. */
@Singleton
class DesktopLyricOverlay @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settingsManager: SettingsManager,
    private val player: PlayerController
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate +
        CoroutineExceptionHandler { _, error -> fail(DesktopLyricStage.UPDATE, error) })
    private lateinit var windowContext: Context
    private lateinit var windowManager: WindowManager
    private var overlay: DesktopLyricContent? = null
    private var params: WindowManager.LayoutParams? = null
    private var windowToken: Any? = null
    private var captionJob: Job? = null
    private var permissionWatcher: AppOpsManager.OnOpChangedListener? = null
    private var style: DesktopLyricStyle? = null
    private var caption = DesktopLyricCaption("LX Music")
    private var drawTimeout: Job? = null
    private val positionPrefs = context.getSharedPreferences("lx_desktop_lyric_window", Context.MODE_PRIVATE)
    private var xDp = positionPrefs.getFloat("xDp", 0f).takeIf(Float::isFinite) ?: 0f
    private var yDp = positionPrefs.getFloat("yDp", 100f).takeIf(Float::isFinite) ?: 100f
    private val hosts = DesktopLyricHosts()
    private val hosted = MutableStateFlow(false)

    init {
        scope.launch {
            combine(player.currentMusicInfo, player.isPlaying) { track, playing -> (track != null) to playing }
                .distinctUntilChanged().collect { (hasTrack, playing) ->
                    hosted.value = hosts.playback(hasTrack, playing)
                }
        }
        context.registerComponentCallbacks(object : ComponentCallbacks {
            override fun onConfigurationChanged(newConfig: Configuration) {
                scope.launch { runCatching { applyPlacement() }.onFailure { fail(DesktopLyricStage.WINDOW, it) } }
            }
            override fun onLowMemory() = Unit
        })
        scope.launch {
            try {
                val styles = settingsManager.settingsFlow.map(DesktopLyricStyle::from).distinctUntilChanged()
                combine(styles, hosted, ::Pair).collect { (next, _) ->
                    style = next
                    reconcile()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(DesktopLyricStage.UPDATE, e)
            }
        }
    }

    fun setActivityVisible(token: Any, visible: Boolean) {
        hosted.value = hosts.activity(token, visible)
    }

    fun refreshPermission() = reconcile()

    fun reopenAndResetPosition() {
        xDp = 12f
        yDp = 120f
        savePosition()
        clearWindow()
        reconcile()
    }

    private fun reconcile() {
        val current = style ?: return
        if (!current.enabled || !hosted.value) {
            stopWatchingPermission()
            clearWindow()
            DesktopLyricRuntime.report(DesktopLyricStatus.Inactive)
            return
        }
        runCatching { watchPermission() }.onFailure { Log.w(TAG, "Could not monitor overlay permission", it) }
        if (!Settings.canDrawOverlays(context)) {
            fail(DesktopLyricStage.PERMISSION)
            return
        }
        try {
            if (overlay == null) attachOverlay() else {
                overlay?.render(caption, current)
                applyPlacement()
            }
        } catch (e: Exception) {
            fail(DesktopLyricStage.WINDOW, e)
            return
        }
        val presentation = current.presentation()
        if (captionJob?.isActive != true || captionPresentation != presentation) {
            observeCaption(presentation)
        }
    }

    private var captionPresentation: DesktopLyricPresentation? = null

    private fun observeCaption(presentation: DesktopLyricPresentation) {
        captionJob?.cancel()
        captionPresentation = presentation
        captionJob = scope.launch {
            combine(player.currentMusicInfo, player.lyricLines, player.isPlaying,
                player.progress.map { it.nowPlayTime }.distinctUntilChanged()
            ) { music, lines, playing, _ -> Triple(music?.musicInfo?.name.orEmpty(), lines, playing) }
                .collectLatest { (title, lines, playing) ->
                    val fallback = title.ifBlank { "LX Music" }
                    var selectedIndex = Int.MIN_VALUE
                    do {
                        val position = player.lyricPlaybackPosition()
                        val index = desktopLyricLineIndex(lines, position)
                        if (index != selectedIndex) {
                            selectedIndex = index
                            val updated = desktopLyricFrame(lines, index, fallback, playing, presentation)
                            if (caption != updated) {
                                caption = updated
                                style?.let { overlay?.render(caption, it) }
                            }
                        }
                        overlay?.setPlaybackPosition(position)
                        if (!playing || lines.isEmpty()) break
                        delay(if (caption.words != null) 33L else 125L)
                    } while (true)
                }
        }
    }

    private fun watchPermission() {
        if (permissionWatcher != null) return
        val watcher = AppOpsManager.OnOpChangedListener { _, _ -> scope.launch { reconcile() } }
        context.getSystemService(AppOpsManager::class.java)
            .startWatchingMode(AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW, context.packageName, watcher)
        permissionWatcher = watcher
    }

    private fun stopWatchingPermission() {
        val watcher = permissionWatcher ?: return
        permissionWatcher = null
        runCatching { context.getSystemService(AppOpsManager::class.java).stopWatchingMode(watcher) }
            .onFailure { Log.w(TAG, "Could not stop overlay permission listener", it) }
    }

    private fun attachOverlay() {
        DesktopLyricRuntime.report(DesktopLyricStatus.Starting)
        val display = context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && display != null) {
            try {
                val windowContext = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    context.createWindowContext(display, overlayType(), null)
                } else {
                    context.createDisplayContext(display).createWindowContext(overlayType(), null)
                }
                attachOverlay(windowContext)
                return
            } catch (e: SecurityException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Window-context attach failed; trying the default display manager", e)
            }
        }
        attachOverlay(context)
    }

    private fun attachOverlay(hostContext: Context) {
        windowContext = hostContext
        windowManager = checkNotNull(hostContext.getSystemService(WindowManager::class.java))
        val token = Any()
        windowToken = token
        val view = DesktopLyricContent(hostContext) { drawn ->
            if (windowToken === token) DesktopLyricRuntime.frame(drawn)
        }.apply {
            render(caption, checkNotNull(style))
            addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                if (this === this@DesktopLyricOverlay.overlay && isAttachedToWindow) {
                    runCatching { applyPlacement() }.onFailure { fail(DesktopLyricStage.WINDOW, it) }
                }
            }
        }
        val layout = WindowManager.LayoutParams().apply {
            type = overlayType()
            format = PixelFormat.TRANSLUCENT
            height = WindowManager.LayoutParams.WRAP_CONTENT
            gravity = Gravity.TOP or Gravity.LEFT
            title = "LX Music Desktop Lyric"
        }
        overlay = view
        params = layout
        try {
            applyPlacement(updateAttached = false)
            installDrag(view)
            windowManager.addView(view, layout)
        } catch (e: Exception) {
            removeOverlay()
            throw e
        }
        drawTimeout = scope.launch {
            delay(2500)
            if (overlay === view) DesktopLyricRuntime.frameTimedOut()
        }
    }

    private fun applyPlacement(updateAttached: Boolean = true) {
        val view = overlay ?: return
        val style = style ?: return
        val layout = params ?: return
        val density = windowContext.resources.displayMetrics.density
        val (availableWidth, availableHeight) = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val metrics = windowManager.currentWindowMetrics
                val insets = metrics.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                (metrics.bounds.width() - insets.left - insets.right) to (metrics.bounds.height() - insets.top - insets.bottom)
            } else {
                @Suppress("DEPRECATION") val size = android.graphics.Point().also { windowManager.defaultDisplay.getSize(it) }
                size.x to size.y
            }
        }.getOrElse {
            val metrics = windowContext.resources.displayMetrics
            metrics.widthPixels to metrics.heightPixels
        }
        val placement = desktopLyricPlacement(style.widthDp, (xDp * density).roundToInt(), (yDp * density).roundToInt(),
            view.height, availableWidth, availableHeight, density)
        val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            (if (style.locked) WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE else 0)
        val maximum = if (style.locked && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            windowContext.getSystemService(InputManager::class.java).maximumObscuringOpacityForTouch
        } else 1f
        val alpha = desktopLyricWindowAlpha(style.opacity, style.locked, maximum)
        if (layout.width == placement.width && layout.x == placement.x && layout.y == placement.y &&
            layout.flags == flags && layout.alpha == alpha) return
        layout.width = placement.width
        layout.x = placement.x
        layout.y = placement.y
        layout.flags = flags
        layout.alpha = alpha
        if (updateAttached && view.isAttachedToWindow) windowManager.updateViewLayout(view, layout)
    }

    private fun installDrag(view: DesktopLyricContent) {
        val slop = ViewConfiguration.get(windowContext).scaledTouchSlop
        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        var dragging = false
        view.setOnTouchListener { _, event ->
            if (style?.locked != false) return@setOnTouchListener false
            val layout = params ?: return@setOnTouchListener false
            val density = windowContext.resources.displayMetrics.density
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = layout.x; startY = layout.y
                    touchX = event.rawX; touchY = event.rawY
                    dragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - touchX
                    val dy = event.rawY - touchY
                    if (dragging || abs(dx) > slop || abs(dy) > slop) {
                        dragging = true
                        xDp = (startX + dx) / density
                        yDp = (startY + dy) / density
                        runCatching { applyPlacement() }.onFailure { fail(DesktopLyricStage.WINDOW, it) }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (dragging) {
                        xDp = layout.x / density
                        yDp = layout.y / density
                        savePosition()
                    }
                    dragging = false
                    true
                }
                else -> false
            }
        }
    }

    private fun savePosition() {
        positionPrefs.edit().putFloat("xDp", xDp).putFloat("yDp", yDp).apply()
    }

    private fun fail(stage: DesktopLyricStage, error: Throwable? = null) {
        val effective = if (!Settings.canDrawOverlays(context)) DesktopLyricStage.PERMISSION else stage
        Log.w(TAG, "Desktop lyrics stage ${effective.code}", error)
        DesktopLyricRuntime.report(DesktopLyricStatus.Failed(effective, error?.javaClass?.simpleName))
        clearWindow()
    }

    private fun removeOverlay() {
        drawTimeout?.cancel()
        windowToken = null
        val view = overlay
        overlay = null
        params = null
        if (view != null) runCatching { windowManager.removeViewImmediate(view) }
    }

    private fun clearWindow() {
        captionJob?.cancel()
        captionJob = null
        captionPresentation = null
        caption = DesktopLyricCaption("LX Music")
        removeOverlay()
    }

    private companion object {
        const val TAG = "DesktopLyric"

        private fun overlayType(): Int = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_SYSTEM_ALERT
        }
    }
}
