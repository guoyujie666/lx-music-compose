package cn.guoyujie666.music.compose.core.userapi

import android.content.Context
import android.os.Bundle
import cn.guoyujie666.music.compose.core.event.AppEvent
import cn.guoyujie666.music.compose.core.event.EventBus
import cn.guoyujie666.music.compose.core.model.KnownSources
import cn.guoyujie666.music.compose.core.model.Quality
import cn.guoyujie666.music.compose.core.model.UserApiInfo
import cn.guoyujie666.music.compose.core.model.UserApiSourceInfo
import cn.guoyujie666.music.compose.core.model.UserApiStatus
import cn.guoyujie666.music.compose.core.model.UserApiUpdateAlert
import cn.guoyujie666.music.compose.core.music.SourceRegistry
import cn.toside.music.mobile.userApi.QuickJsEngine
import dagger.hilt.android.qualifiers.ApplicationContext
import io.ktor.client.HttpClient
import io.ktor.client.request.forms.FormDataContent
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.request.preparePost
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Manages user-defined API scripts loaded via QuickJS.
 *
 * Ported from src/core/userApi.ts, src/core/init/userApi/index.ts.
 *
 * Responsibilities:
 * - Load/unload user API scripts into QuickJS engine
 * - Track script metadata (name, author, version, sources)
 * - Forward HTTP requests from scripts (lx.request()) via Ktor HttpClient
 * - Bridge QuickJS events to the app's event bus
 * - Register user sources into the SourceRegistry
 */
@Singleton
class UserApiManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val eventBus: EventBus,
    private val sourceRegistry: SourceRegistry,
    private val httpClient: HttpClient
) {
    private val _apiList = MutableStateFlow<List<UserApiInfo>>(emptyList())
    val apiList: StateFlow<List<UserApiInfo>> = _apiList.asStateFlow()

    private val _status = MutableStateFlow(UserApiStatus(status = false))
    val status: StateFlow<UserApiStatus> = _status.asStateFlow()

    // Update alert state — UI collects this to show a dialog
    private val _updateAlert = MutableStateFlow<UserApiUpdateAlert?>(null)
    val updateAlert: StateFlow<UserApiUpdateAlert?> = _updateAlert.asStateFlow()

    fun dismissUpdateAlert() {
        _updateAlert.update { if (it?.isUpdating == true) it else null }
    }

    private val apiStoreLock = Any()
    private val originalUpdateLock = Mutex()
    @Volatile private var originalLinkUpdateId: String? = null
    private fun originalImportUrl(apiId: String): String? = prefs.getString("origin_url_$apiId", null)
    fun hasOriginalImportUrl(apiId: String): Boolean =
        _apiList.value.any { it.id == apiId } && originalImportUrl(apiId)?.let(::isValidUserApiImportUrl) == true

    // Persistence
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val prefs = context.getSharedPreferences("lx_user_api", Context.MODE_PRIVATE)
    private val scriptsStore = context.getSharedPreferences("lx_user_api_scripts", Context.MODE_PRIVATE)

    // Active engine instances, keyed by apiId
    private val engineStateLock = Any()
    private val activeEngines = ConcurrentHashMap<String, QuickJsEngine>()

    // Map of apiId → userApiSourceId (e.g., "user_api_1" → SourceRegistry id)
    private val registeredSourceIds = ConcurrentHashMap<String, String>()

    // Coroutine scope for HTTP requests from scripts
    private val sodaLoadLock = Mutex()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // Track pending HTTP requests from scripts, scoped per (engine identity, requestKey)
    private class PendingHttpRequestKey(
        val engine: QuickJsEngine,
        val requestKey: String,
    ) {
        override fun equals(other: Any?): Boolean =
            this === other || (other is PendingHttpRequestKey && engine === other.engine && requestKey == other.requestKey)

        override fun hashCode(): Int =
            31 * System.identityHashCode(engine) + requestKey.hashCode()
    }
    private val pendingHttpRequests = ConcurrentHashMap<PendingHttpRequestKey, Job>()

    // Track script load time to handle init window for UnhandledPromiseRejectionException
    private val loadTimeByApi = ConcurrentHashMap<String, Long>()

    private fun detachPendingRequestsLocked(engine: QuickJsEngine): List<Job> {
        val cancelled = mutableListOf<Job>()
        val iterator = pendingHttpRequests.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (entry.key.engine === engine) {
                if (pendingHttpRequests.remove(entry.key, entry.value)) {
                    cancelled.add(entry.value)
                }
            }
        }
        return cancelled
    }

    private fun clearEngineCallbacks(engine: QuickJsEngine) {
        engine.onHttpRequest = null
        engine.onCancelRequest = null
        engine.onApiAction = null
        engine.onLog = null
        engine.onInitSuccess = null
        engine.onInitFailed = null
        engine.onShowUpdateAlert = null
    }

    init {
        // Load saved APIs on startup
        try {
            val saved = prefs.getString("api_list_json", null)
            if (saved != null) {
                val list = json.parseToJsonElement(saved).jsonArray.map {
                    val o = it.jsonObject
                    UserApiInfo(
                        id = o["id"]?.jsonPrimitive?.content ?: "",
                        name = o["name"]?.jsonPrimitive?.content ?: "",
                        description = o["description"]?.jsonPrimitive?.content ?: "",
                        version = o["version"]?.jsonPrimitive?.content ?: "1.0.0",
                        author = o["author"]?.jsonPrimitive?.content ?: "",
                        homepage = o["homepage"]?.jsonPrimitive?.content ?: "",
                        allowShowUpdateAlert = o["allowShowUpdateAlert"]?.jsonPrimitive?.boolean ?: true
                    )
                }
                _apiList.value = list
            }
        } catch (_: Exception) {}
    }

    private fun saveApiList() {
        val arr = JSONArray()
        _apiList.value.forEach { api ->
            arr.put(
                JSONObject().apply {
                    put("id", api.id)
                    put("name", api.name)
                    put("description", api.description)
                    put("version", api.version)
                    put("author", api.author)
                    put("homepage", api.homepage)
                    put("allowShowUpdateAlert", api.allowShowUpdateAlert)
                }
            )
        }
        prefs.edit().putString("api_list_json", arr.toString()).apply()
    }

    /**
     * Import a user API from script content.
     */
    fun importApi(
        script: String,
        metadata: UserApiInfo,
        originalUrl: String? = null,
    ): Result<UserApiInfo> = synchronized(apiStoreLock) {
        if (metadata.name.isBlank()) return@synchronized Result.failure(IllegalArgumentException("Name required"))
        if (metadata.id.isBlank()) return@synchronized Result.failure(IllegalArgumentException("ID required"))
        if (_apiList.value.any { it.id == metadata.id }) {
            return@synchronized Result.failure(IllegalStateException("API with this ID already exists"))
        }
        val origin = originalUrl?.let(::validatedUserApiImportUrl)
        if (originalUrl != null && origin == null) {
            return@synchronized Result.failure(IllegalArgumentException("Invalid source URL"))
        }
        val apiInfo = metadata.copy()
        // Local provenance only: never serialize potentially private import URLs into sync or backup metadata.
        if (origin != null) prefs.edit().putString("origin_url_${apiInfo.id}", origin).apply()
        scriptsStore.edit().putString(apiInfo.id, script).apply()
        _apiList.update { it + apiInfo }
        saveApiList()
        Result.success(apiInfo)
    }

    /**
     * Attempt the original user-imported URL only on an explicit update-dialog action.
     * Keep the stored script and metadata unchanged until the candidate initializes.
     */
    fun tryOriginalLinkUpdate(alert: UserApiUpdateAlert) {
        val id = alert.apiId ?: return
        if (alert.isError || alert.isUpdating || !alert.canUpdateFromOriginalUrl || !hasOriginalImportUrl(id)) return
        if (!originalUpdateLock.tryLock()) return
        val busy = alert.copy(isUpdating = true, updateAttemptMessage = null)
        if (!_updateAlert.compareAndSet(alert, busy)) {
            originalUpdateLock.unlock()
            return
        }
        scope.launch {
            originalLinkUpdateId = id
            var oldInfo: UserApiInfo? = null
            var trial: QuickJsEngine? = null
            var trialStarted = false
            var committed = false
            var message = "更新失败，已保留原音源"
            try {
                val original = synchronized(apiStoreLock) {
                    val info = _apiList.value.firstOrNull { it.id == id }
                    val script = scriptsStore.getString(id, null)
                    val url = originalImportUrl(id)
                    if (info == null || script == null || url == null) null else Triple(info, script, url)
                } ?: throw IllegalStateException("原音源已不存在")
                oldInfo = original.first
                if (getActiveId() != id) throw IllegalStateException("音源已切换，请重新打开更新提示")
                val downloaded = downloadUserApiScript(original.third)
                if (downloaded.script == original.second) {
                    message = "原链接内容未变化，已保留当前音源"
                    return@launch
                }
                // An old alert must not reactivate or overwrite a deleted or switched source.
                if (getActiveId() != id || synchronized(apiStoreLock) {
                        _apiList.value.none { it.id == id } || scriptsStore.getString(id, null) != original.second
                    }) throw IllegalStateException("音源状态已变化")
                val candidate = updatedUserApiMetadata(original.first, downloaded.script)
                val init = CompletableDeferred<Boolean>()
                val startedAt = android.os.SystemClock.elapsedRealtime()
                trialStarted = true
                trial = loadApiInternal(candidate, downloaded.script, init)
                val initialized = withTimeoutOrNull(15_000L) { init.await() } == true
                if (!initialized) throw IllegalStateException("新音源初始化失败或超时")
                // Existing engines may report a late rejection during their ten-second init window.
                val remaining = (10_000L - (android.os.SystemClock.elapsedRealtime() - startedAt)).coerceAtLeast(0)
                if (remaining > 0) {
                    withTimeoutOrNull(remaining) {
                        status.first { it.apiInfo?.id == id && !it.status && it.message != null }
                    }?.let { throw IllegalStateException("新音源初始化失败") }
                }
                synchronized(engineStateLock) {
                    if (getActiveId() != id || trial == null || activeEngines[id] !== trial ||
                        !_status.value.status || _status.value.apiInfo?.id != id) {
                        throw IllegalStateException("音源状态已变化或初始化失败")
                    }
                    synchronized(apiStoreLock) {
                        if (_apiList.value.none { it.id == id } || scriptsStore.getString(id, null) != original.second) {
                            throw IllegalStateException("音源状态已变化")
                        }
                        scriptsStore.edit().putString(id, downloaded.script).apply()
                        _apiList.update { list -> list.map { if (it.id == id) candidate else it } }
                        saveApiList()
                        committed = true
                    }
                }
                message = "已从原链接更新音源"
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Never display a private URL or a script-provided error in this summary.
                message = "原链接更新失败，已保留原音源"
            } finally {
                if (trialStarted && !committed) {
                    // Only restore the source if still selected and unchanged; do not resurrect removed sources.
                    val restore = synchronized(apiStoreLock) { _apiList.value.firstOrNull { it.id == id } }
                    if (restore != null && restore == oldInfo && getActiveId() == id &&
                        synchronized(engineStateLock) { activeEngines[id] === trial || activeEngines[id] == null }) {
                        runCatching { loadApiInternal(restore, requireSelected = true) }
                    }
                }
                originalLinkUpdateId = null
                _updateAlert.compareAndSet(busy, alert.copy(
                    isUpdating = false,
                    updateAttemptMessage = message,
                    canUpdateFromOriginalUrl = hasOriginalImportUrl(id),
                ))
                originalUpdateLock.unlock()
            }
        }
    }

    /**
     * Load a user API script into the QuickJS engine.
     */
    fun loadApi(apiInfo: UserApiInfo) {
        loadApiInternal(apiInfo)
    }

    private fun loadApiInternal(
        apiInfo: UserApiInfo,
        scriptOverride: String? = null,
        initResult: CompletableDeferred<Boolean>? = null,
        requireSelected: Boolean = initResult != null,
    ): QuickJsEngine? {
        val sourceId = "user_api_${apiInfo.id}"
        val engine = QuickJsEngine(context)
        val loadStartTime = System.currentTimeMillis()

        fun isCurrentEngine(): Boolean = activeEngines[apiInfo.id] === engine

        // === HTTP request forwarding from script ===
        // When the script calls lx.request(url, options, callback),
        // we make a real HTTP request via Ktor and send the response back.
        engine.onHttpRequest = onHttp@{ requestKey: String, url: String, optionsStr: String ->
            if (!isCurrentEngine()) return@onHttp
            val job = scope.launch(start = CoroutineStart.LAZY) {
                try {
                    val options = JSONObject(optionsStr)
                    val method = options.optString("method", "get").lowercase()
                    val headers = options.optJSONObject("headers")
                    val body = if (options.isNull("body")) null else options.optString("body", "")
                    val form = options.optJSONObject("form")
                    val formData = options.optJSONObject("formData")
                    val timeoutMs = options.optLong("timeout", 30_000L).coerceIn(1_000L, 120_000L)
                    val binary = options.optBoolean("binary", false)

                    android.util.Log.d("UserApi", "HTTP $method $url")

                    val result = withTimeout(timeoutMs) {
                        val response = when (method) {
                            "get" -> {
                                httpClient.prepareGet(url) {
                                    headers?.let { h ->
                                        h.keys().forEach { key -> header(key, h.getString(key)) }
                                    }
                                }.execute()
                            }
                            "post" -> {
                                httpClient.preparePost(url) {
                                    headers?.let { h ->
                                        h.keys().forEach { key -> header(key, h.getString(key)) }
                                    }
                                    when {
                                        body != null -> {
                                            contentType(ContentType.Application.Json)
                                            setBody(body)
                                        }
                                        form != null -> {
                                            val params = form.keys().asSequence().map { k ->
                                                k to form.getString(k)
                                            }.toList()
                                            setBody(FormDataContent(io.ktor.http.Parameters.build {
                                                params.forEach { (k, v) -> append(k, v) }
                                            }))
                                        }
                                        formData != null -> {
                                            setBody(formData.toString())
                                        }
                                    }
                                }.execute()
                            }
                            else -> throw UnsupportedOperationException("HTTP method $method not supported")
                        }

                        val statusCode = response.status.value
                        val statusMessage = response.status.description
                        val responseHeaders = JSONObject().apply {
                            response.headers.forEach { name, values ->
                                put(name, values.joinToString(", "))
                            }
                        }
                        val responseBody = response.bodyAsText()

                        // Parse body as JSON if possible so the script can access
                        // structured fields (e.g. body.code) instead of treating
                        // everything as a raw string
                        val bodyValue: Any = if (binary) {
                            responseBody
                        } else {
                            try {
                                JSONObject(responseBody)
                            } catch (_: Exception) {
                                try {
                                    JSONArray(responseBody)
                                } catch (_: Exception) {
                                    responseBody
                                }
                            }
                        }

                        android.util.Log.d("UserApi", "HTTP $method $url → status=$statusCode bodyLen=${responseBody.length} body=${responseBody.take(200)}")

                        JSONObject().apply {
                            put("statusCode", statusCode)
                            put("statusMessage", statusMessage)
                            put("headers", responseHeaders)
                            put("body", bodyValue)
                        }
                    }

                    // Atomically verify engine is still active while sending response
                    val responsePayload = JSONObject().apply {
                        put("requestKey", requestKey)
                        put("response", result)
                    }.toString()
                    synchronized(engineStateLock) {
                        if (isCurrentEngine()) {
                            engine.sendAction("response", responsePayload)
                        }
                    }
                } catch (te: TimeoutCancellationException) {
                    android.util.Log.w("UserApi", "HTTP $url TIMED OUT: ${te.message}")
                    val errorPayload = JSONObject().apply {
                        put("requestKey", requestKey)
                        put("error", "HTTP request timeout")
                    }.toString()
                    synchronized(engineStateLock) {
                        if (isCurrentEngine()) {
                            engine.sendAction("response", errorPayload)
                        }
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    android.util.Log.e("UserApi", "HTTP $url FAILED: ${e.message}")
                    val errorPayload = JSONObject().apply {
                        put("requestKey", requestKey)
                        put("error", e.message ?: "HTTP request failed")
                    }.toString()
                    synchronized(engineStateLock) {
                        if (isCurrentEngine()) {
                            engine.sendAction("response", errorPayload)
                        }
                    }
                }
            }
            val pendingKey = PendingHttpRequestKey(engine, requestKey)
            var replacedJob: Job? = null
            val registered = synchronized(engineStateLock) {
                if (!isCurrentEngine()) {
                    false
                } else {
                    replacedJob = pendingHttpRequests.put(pendingKey, job)
                    true
                }
            }
            replacedJob?.cancel()
            if (!registered) {
                job.cancel()
                return@onHttp
            }
            job.invokeOnCompletion {
                synchronized(engineStateLock) {
                    pendingHttpRequests.remove(pendingKey, job)
                }
            }
            job.start()
        }

        // === Cancel HTTP request ===
        engine.onCancelRequest = { requestKey: String ->
            val pendingKey = PendingHttpRequestKey(engine, requestKey)
            val toCancel = synchronized(engineStateLock) {
                pendingHttpRequests.remove(pendingKey)
            }
            toCancel?.cancel()
        }

        // === API response from script (musicUrl/lyric/pic results) ===
        engine.onApiAction = onAction@{ action: String, data: String ->
            if (action == "response") {
                // Script is responding to our musicUrl/lyric/pic query
                try {
                    val bridge = synchronized(engineStateLock) {
                        if (!isCurrentEngine()) null
                        else sourceRegistry.getSource(sourceId) as? UserApiSourceBridge
                    }
                    if (bridge != null) {
                        val reqKey = try {
                            JSONObject(data).optString("requestKey", "")
                        } catch (_: Exception) { "" }
                        bridge.onScriptResponse(reqKey, data)
                    }
                } catch (_: Exception) {}
            }
            // "init" is handled in onInitSuccess
        }

        engine.onLog = onLog@{ type: String, message: String ->
            val active = synchronized(engineStateLock) { isCurrentEngine() }
            if (!active) return@onLog
            scope.launch {
                eventBus.emit(AppEvent.ApiLog(type, message))
            }
        }

        // === Init success: script loaded and called lx.send('inited', ...) ===
        val initDataReceived = AtomicBoolean(false)
        var fallbackJob: kotlinx.coroutines.Job? = null

        engine.onInitSuccess = onInitOk@{ initData: String? ->
            if (initData == null) return@onInitOk
            val sourcesMap = try {
                val parsed = JSONObject(initData)
                val info = parsed.optJSONObject("info")
                val status = parsed.optBoolean("status", false)
                if (!status || info == null) {
                    emptyMap()
                } else {
                    val sourcesObj = info.optJSONObject("sources")
                    if (sourcesObj == null) {
                        emptyMap()
                    } else {
                        val map = mutableMapOf<String, UserApiSourceInfo>()
                        val sourceNames = KnownSources.all + KnownSources.QS
                        for (srcName in sourceNames) {
                            val srcObj = sourcesObj.optJSONObject(srcName) ?: continue
                            if (srcObj.optString("type", "") != "music") continue
                            val actions = srcObj.optJSONArray("actions")?.let { arr ->
                                (0 until arr.length()).map { arr.getString(it) }
                            } ?: emptyList()
                            val qualitys = srcObj.optJSONArray("qualitys")?.let { arr ->
                                (0 until arr.length()).map { arr.getString(it) }
                            } ?: emptyList()
                            map[srcName] = UserApiSourceInfo(
                                name = apiInfo.name,
                                type = "music",
                                actions = actions,
                                qualitys = qualitys
                            )
                        }
                        map
                    }
                }
            } catch (e: Exception) {
                android.util.Log.e("UserApi", "Failed to parse init data: ${e.message}")
                initResult?.complete(false)
                return@onInitOk
            }

            synchronized(engineStateLock) {
                if (!isCurrentEngine()) return@onInitOk
                if (!initDataReceived.compareAndSet(false, true)) return@onInitOk
                android.util.Log.d("UserApi", "onInitSuccess with data: ${initData.take(300)}")
                val updatedApiInfo = apiInfo.copy(sources = sourcesMap)
                val sodaActions = updatedApiInfo.preferredSodaRoute()?.declaration(updatedApiInfo)?.actions.orEmpty()
                prefs.edit().putStringSet("soda_actions_${apiInfo.id}", sodaActions.toSet()).apply()
                if (sourcesMap.isNotEmpty()) {
                    registeredSourceIds[apiInfo.id] = sourceId
                    registerAsSource(sourceId, updatedApiInfo)
                    _status.value = UserApiStatus(status = true, apiInfo = updatedApiInfo)
                    android.util.Log.d("UserApi", "Registered sources: ${sourcesMap.keys}")
                    initResult?.complete(true)
                } else {
                    initResult?.complete(false)
                }
            }
        }

        engine.onInitFailed = onInitFail@{ error ->
            synchronized(engineStateLock) {
                if (!isCurrentEngine()) return@onInitFail
                fallbackJob?.cancel()
                fallbackJob = null
                // Unregister source during the init window (first 10s after loadScript)
                // This handles the race where onInitSuccess registers the source
                // before callJS throws an UnhandledPromiseRejectionException
                val loadTime = loadTimeByApi[apiInfo.id] ?: loadStartTime
                val inInitWindow = System.currentTimeMillis() - loadTime < 10000
                if (!initDataReceived.get() || inInitWindow) {
                    initDataReceived.set(true)
                    if (inInitWindow) {
                        sourceRegistry.unregister(sourceId)
                        registeredSourceIds.remove(apiInfo.id, sourceId)
                        android.util.Log.d("UserApi", "Init failed during init window, unregistered $sourceId")
                    }
                }
                prefs.edit().remove("soda_actions_${apiInfo.id}").apply()
                _status.value = UserApiStatus(
                    status = false,
                    message = error,
                    apiInfo = apiInfo
                )
                initResult?.complete(false)
                if (originalLinkUpdateId != apiInfo.id) {
                    _updateAlert.value = UserApiUpdateAlert(
                        name = apiInfo.name,
                        log = "初始化失败: $error",
                        updateUrl = null,
                        isError = true,
                        apiId = apiInfo.id,
                    )
                }
            }
        }

        engine.onShowUpdateAlert = onAlert@{ log, updateUrl ->
            synchronized(engineStateLock) {
                if (!isCurrentEngine() || originalLinkUpdateId == apiInfo.id ||
                    _updateAlert.value?.let { it.apiId == apiInfo.id && (it.isUpdating || it.updateAttemptMessage != null) } == true
                ) return@onAlert
                android.util.Log.d("UserApi", "Update alert from ${apiInfo.name}: $log, url=$updateUrl")
                _updateAlert.value = UserApiUpdateAlert(
                    name = apiInfo.name,
                    log = log,
                    updateUrl = updateUrl,
                    apiId = apiInfo.id,
                    canUpdateFromOriginalUrl = hasOriginalImportUrl(apiInfo.id),
                )
            }
        }

        // Build script info bundle and load
        val bundle = Bundle().apply {
            putString("id", apiInfo.id)
            putString("name", apiInfo.name)
            putString("description", apiInfo.description)
            putString("version", apiInfo.version)
            putString("author", apiInfo.author)
            putString("homepage", apiInfo.homepage)
            putString("script", scriptOverride ?: scriptsStore.getString(apiInfo.id, "").orEmpty())
        }

        // Register engine BEFORE loadScript so fast HTTP requests / init callbacks
        // fired during script evaluation are not dropped, and atomically retire any old engine.
        var previousEngine: QuickJsEngine? = null
        var previousJobs: List<Job> = emptyList()
        synchronized(engineStateLock) {
            if (_apiList.value.none { it.id == apiInfo.id } || (requireSelected && getActiveId() != apiInfo.id)) {
                initResult?.complete(false)
                return null
            }
            previousEngine = activeEngines.put(apiInfo.id, engine)
            if (initResult != null) _status.value = UserApiStatus(status = false, apiInfo = apiInfo)
            loadTimeByApi[apiInfo.id] = loadStartTime
            if (previousEngine != null) {
                clearEngineCallbacks(previousEngine!!)
                previousJobs = detachPendingRequestsLocked(previousEngine!!)
                registeredSourceIds.remove(apiInfo.id)?.let { sourceRegistry.unregister(it) }
            }
        }
        previousJobs.forEach { it.cancel() }
        previousEngine?.let { runCatching { it.destroy() } }

        if (runCatching { engine.loadScript(bundle) }.getOrDefault(false)) {
            android.util.Log.d("UserApi", "loadApi: loadScript OK, waiting for init...")
            var staleJobs: List<Job> = emptyList()
            val stillCurrent = synchronized(engineStateLock) {
                if (isCurrentEngine()) {
                    registeredSourceIds[apiInfo.id] = sourceId
                    true
                } else {
                    clearEngineCallbacks(engine)
                    staleJobs = detachPendingRequestsLocked(engine)
                    false
                }
            }
            if (!stillCurrent) {
                staleJobs.forEach { it.cancel() }
                engine.destroy()
                initResult?.complete(false)
                return null
            }
            return engine
        } else {
            android.util.Log.e("UserApi", "loadApi: loadScript FAILED for ${apiInfo.name}")
            val failedJobs = synchronized(engineStateLock) {
                clearEngineCallbacks(engine)
                if (activeEngines.remove(apiInfo.id, engine)) {
                    prefs.edit().remove("soda_actions_${apiInfo.id}").apply()
                    loadTimeByApi.remove(apiInfo.id, loadStartTime)
                    if (registeredSourceIds.remove(apiInfo.id, sourceId)) {
                        sourceRegistry.unregister(sourceId)
                    }
                }
                detachPendingRequestsLocked(engine)
            }
            failedJobs.forEach { it.cancel() }
            engine.destroy()
            initResult?.complete(false)
            return null
        }
    }

    /**
     * Send an action to a loaded script (for musicUrl/lyric/pic queries).
     */
    fun sendAction(apiId: String, action: String, data: String): Boolean {
        return synchronized(engineStateLock) {
            activeEngines[apiId]?.sendAction(action, data) ?: false
        }
    }

    /**
     * Unload and destroy a script engine.
     */
    fun unloadApi(apiId: String) {
        var detachedEngine: QuickJsEngine? = null
        var cancelledJobs: List<Job> = emptyList()
        synchronized(engineStateLock) {
            val engine = activeEngines.remove(apiId) ?: return
            detachedEngine = engine
            clearEngineCallbacks(engine)
            val sourceId = registeredSourceIds.remove(apiId)
            loadTimeByApi.remove(apiId)
            cancelledJobs = detachPendingRequestsLocked(engine)
            sourceId?.let { sourceRegistry.unregister(it) }
            if (_status.value.apiInfo?.id == apiId || activeEngines.isEmpty()) {
                _status.value = UserApiStatus(status = false)
            }
        }
        cancelledJobs.forEach { it.cancel() }
        detachedEngine?.destroy()
    }

    /**
     * Remove a user API completely.
     */
    fun removeApi(apiId: String) {
        synchronized(engineStateLock) {
            synchronized(apiStoreLock) {
                // Retire the stored identity first. A concurrent late update/rollback
                // cannot re-register it after deletion.
                _apiList.update { list -> list.filterNot { it.id == apiId } }
                saveApiList()
                scriptsStore.edit().remove(apiId).apply()
                prefs.edit().remove("soda_actions_$apiId").remove("origin_url_$apiId").apply()
                if (getActiveId() == apiId) prefs.edit().remove("active_id").apply()
            }
        }
        unloadApi(apiId)
    }

    /**
     * Switch to a specific source — destroys all other engines, loads only the selected one.
     */
    fun switchToSource(id: String) {
        setActiveId(id)
        // Destroy all other engines
        activeEngines.keys.toList().forEach { engineId ->
            if (engineId != id) unloadApi(engineId)
        }
        // Load the selected source if not already loaded
        if (!activeEngines.containsKey(id)) {
            val api = _apiList.value.find { it.id == id }
            if (api != null) loadApi(api)
        }
    }

    /**
     * Auto-load the saved active source on startup.
     */
    fun autoLoadActive() {
        val activeId = getActiveId() ?: return
        val api = _apiList.value.find { it.id == activeId } ?: return
        android.util.Log.d("UserApi", "autoLoadActive: loading $activeId (${api.name})")
        loadApi(api)
    }

    /** A metadata capability is only advertised by the currently selected script.
     * Remember declarations after Wear releases an idle engine, never infer them from URL support. */
    fun activeSodaActions(): Set<String> {
        val id = getActiveId() ?: return emptySet()
        val bridge = sourceRegistry.getSource("user_api_$id") as? UserApiSourceBridge
        val declared = bridge?.apiInfo?.let { it.preferredSodaRoute()?.declaration(it)?.actions }
        return if (bridge != null) declared.orEmpty().toSet()
        else prefs.getStringSet("soda_actions_$id", emptySet()).orEmpty().toSet()
    }

    internal fun hasActiveSodaAction(action: String): Boolean = action in activeSodaActions()

    fun isActiveSodaBridge(bridge: UserApiSourceBridge): Boolean =
        getActiveId()?.let { sourceRegistry.getSource("user_api_$it") === bridge } == true

    /** Lazy reload for an explicitly selected SD request (Wear may unload its idle script). */
    suspend fun ensureActiveSodaBridge(): UserApiSourceBridge? = withContext(Dispatchers.IO) {
        val id = getActiveId() ?: return@withContext null
        val sourceId = "user_api_$id"
        fun current(): UserApiSourceBridge? =
            if (getActiveId() == id) sourceRegistry.getSource(sourceId) as? UserApiSourceBridge else null
        current()?.let { return@withContext it }
        sodaLoadLock.withLock {
            if (getActiveId() != id) return@withLock null
            current()?.let { return@withLock it }
            val api = _apiList.value.find { it.id == id } ?: return@withLock null
            if (!activeEngines.containsKey(id)) loadApi(api)
            withTimeoutOrNull(4_000L) {
                status.first { getActiveId() != id || (it.apiInfo?.id == id && (it.status || it.message != null)) }
            }
            currentCoroutineContext().ensureActive()
            current()
        }
    }

    /**
     * Get all loaded user API source IDs.
     */
    fun getActiveSourceIds(): List<String> = registeredSourceIds.values.toList()
    fun getActiveId(): String? = prefs.getString("active_id", null)
    fun setActiveId(id: String) = synchronized(engineStateLock) { prefs.edit().putString("active_id", id).apply() }

    /**
     * Check if a source ID is a user API.
     */
    fun isUserApiSource(sourceId: String): Boolean =
        sourceId.startsWith("user_api_")

    /**
     * Clean up all engines (call on app exit).
     */
    fun destroyAll() {
        val enginesToDestroy: List<QuickJsEngine>
        val jobsToCancel: List<Job>
        synchronized(engineStateLock) {
            enginesToDestroy = activeEngines.values.toList()
            enginesToDestroy.forEach { clearEngineCallbacks(it) }
            registeredSourceIds.values.toList().forEach { sourceRegistry.unregister(it) }
            activeEngines.clear()
            registeredSourceIds.clear()
            jobsToCancel = pendingHttpRequests.values.toList()
            pendingHttpRequests.clear()
            loadTimeByApi.clear()
            _status.value = UserApiStatus(status = false)
        }
        jobsToCancel.forEach { it.cancel() }
        enginesToDestroy.forEach { it.destroy() }
        scope.cancel()
    }

    /**
     * Register a loaded script as a music source in SourceRegistry.
     */
    private fun registerAsSource(sourceId: String, apiInfo: UserApiInfo) {
        // Use script-declared source info, or fallback to defaults
        val sourceInfo = apiInfo.sources?.values?.firstOrNull()
            ?: UserApiSourceInfo(
                name = apiInfo.name,
                actions = listOf("musicUrl", "lyric", "pic"),
                qualitys = listOf("128k", "320k", "flac", "flac24bit")
            )

        val source = UserApiSourceBridge(
            sourceId = sourceId,
            sourceName = apiInfo.name,
            sourceInfo = sourceInfo,
            apiInfo = apiInfo,
            apiId = apiInfo.id,
            sendRawAction = { action, data -> sendAction(apiInfo.id, action, data) }
        )

        android.util.Log.d("UserApi", "registerAsSource: registering $sourceId (${apiInfo.name}) with actions=${sourceInfo.actions}")
        sourceRegistry.register(source)
        android.util.Log.d("UserApi", "registerAsSource: total sources now = ${sourceRegistry.count}")
    }
}
