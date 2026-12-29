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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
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

    fun dismissUpdateAlert() { _updateAlert.value = null }

    // Persistence
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val prefs = context.getSharedPreferences("lx_user_api", Context.MODE_PRIVATE)
    private val scriptsStore = context.getSharedPreferences("lx_user_api_scripts", Context.MODE_PRIVATE)

    // Active engine instances, keyed by apiId
    private val activeEngines = ConcurrentHashMap<String, QuickJsEngine>()

    // Map of apiId → userApiSourceId (e.g., "user_api_1" → SourceRegistry id)
    private val registeredSourceIds = ConcurrentHashMap<String, String>()

    // Coroutine scope for HTTP requests from scripts
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // Track pending HTTP requests from scripts (requestKey → Job for cancellation)
    private data class PendingHttpRequest(val engine: QuickJsEngine, val job: Job)
    private val pendingHttpRequests = ConcurrentHashMap<String, PendingHttpRequest>()

    // Track script load time to handle init window for UnhandledPromiseRejectionException
    private val loadTimeByApi = ConcurrentHashMap<String, Long>()

    private fun cancelPendingRequestsFor(engine: QuickJsEngine) {
        val iterator = pendingHttpRequests.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (entry.value.engine === engine) {
                if (pendingHttpRequests.remove(entry.key, entry.value)) {
                    entry.value.job.cancel()
                }
            }
        }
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
        metadata: UserApiInfo
    ): Result<UserApiInfo> {
        if (metadata.name.isBlank()) return Result.failure(IllegalArgumentException("Name required"))
        if (metadata.id.isBlank()) return Result.failure(IllegalArgumentException("ID required"))

        if (_apiList.value.any { it.id == metadata.id }) {
            return Result.failure(IllegalStateException("API with this ID already exists"))
        }

        val apiInfo = metadata.copy()
        _apiList.update { it + apiInfo }
        saveApiList()
        scriptsStore.edit().putString(apiInfo.id, script).apply()

        return Result.success(apiInfo)
    }

    /**
     * Load a user API script into the QuickJS engine.
     */
    fun loadApi(apiInfo: UserApiInfo) {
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

                    // Send response back to script only if this engine is still active
                    if (isCurrentEngine()) {
                        engine.sendAction("response",
                            JSONObject().apply {
                                put("requestKey", requestKey)
                                put("response", result)
                            }.toString()
                        )
                    }
                } catch (te: TimeoutCancellationException) {
                    android.util.Log.w("UserApi", "HTTP $url TIMED OUT: ${te.message}")
                    if (isCurrentEngine()) {
                        engine.sendAction("response",
                            JSONObject().apply {
                                put("requestKey", requestKey)
                                put("error", "HTTP request timeout")
                            }.toString()
                        )
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    android.util.Log.e("UserApi", "HTTP $url FAILED: ${e.message}")
                    if (isCurrentEngine()) {
                        engine.sendAction("response",
                            JSONObject().apply {
                                put("requestKey", requestKey)
                                put("error", e.message ?: "HTTP request failed")
                            }.toString()
                        )
                    }
                }
            }
            val pending = PendingHttpRequest(engine, job)
            pendingHttpRequests.put(requestKey, pending)?.job?.cancel()
            job.invokeOnCompletion { pendingHttpRequests.remove(requestKey, pending) }
            if (isCurrentEngine()) {
                job.start()
            } else {
                pendingHttpRequests.remove(requestKey, pending)
                job.cancel()
            }
        }

        // === Cancel HTTP request ===
        engine.onCancelRequest = { requestKey: String ->
            val existing = pendingHttpRequests[requestKey]
            if (existing != null && existing.engine === engine && pendingHttpRequests.remove(requestKey, existing)) {
                existing.job.cancel()
            }
        }

        // === API response from script (musicUrl/lyric/pic results) ===
        engine.onApiAction = onAction@{ action: String, data: String ->
            if (!isCurrentEngine()) return@onAction
            if (action == "response") {
                // Script is responding to our musicUrl/lyric/pic query
                try {
                    val bridge = sourceRegistry.getSource(sourceId) as? UserApiSourceBridge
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
            if (!isCurrentEngine()) return@onLog
            scope.launch {
                eventBus.emit(AppEvent.ApiLog(type, message))
            }
        }

        // === Init success: script loaded and called lx.send('inited', ...) ===
        val initDataReceived = AtomicBoolean(false)
        var fallbackJob: kotlinx.coroutines.Job? = null

        engine.onInitSuccess = onInitOk@{ initData: String? ->
            if (!isCurrentEngine()) return@onInitOk
            if (initData != null && initDataReceived.compareAndSet(false, true)) {
                android.util.Log.d("UserApi", "onInitSuccess with data: ${initData.take(300)}")
                try {
                    val parsed = JSONObject(initData)
                    val info = parsed.optJSONObject("info")
                    val status = parsed.optBoolean("status", false)

                    if (status && info != null) {
                        val sourcesObj = info.optJSONObject("sources")
                        if (sourcesObj != null) {
                            // Parse sources from script's init data
                            val sourcesMap = mutableMapOf<String, UserApiSourceInfo>()
                            val sourceNames = listOf("kw", "kg", "tx", "wy", "mg", "local")
                            for (srcName in sourceNames) {
                                val srcObj = sourcesObj.optJSONObject(srcName) ?: continue
                                if (srcObj.optString("type", "") != "music") continue
                                val actions = srcObj.optJSONArray("actions")?.let { arr ->
                                    (0 until arr.length()).map { arr.getString(it) }
                                } ?: emptyList()
                                val qualitys = srcObj.optJSONArray("qualitys")?.let { arr ->
                                    (0 until arr.length()).map { arr.getString(it) }
                                } ?: emptyList()
                                sourcesMap[srcName] = UserApiSourceInfo(
                                    name = apiInfo.name,
                                    type = "music",
                                    actions = actions,
                                    qualitys = qualitys
                                )
                            }

                            // Update apiInfo with parsed sources
                            if (sourcesMap.isNotEmpty() && isCurrentEngine()) {
                                val updatedApiInfo = apiInfo.copy(sources = sourcesMap)
                                registeredSourceIds[apiInfo.id] = sourceId
                                registerAsSource(sourceId, updatedApiInfo)
                                _status.value = UserApiStatus(status = true, apiInfo = updatedApiInfo)
                                android.util.Log.d("UserApi", "Registered sources: ${sourcesMap.keys}")
                            }
                        }
                    }
                } catch (e: Exception) {
                    android.util.Log.e("UserApi", "Failed to parse init data: ${e.message}")
                }
            }

        }

        engine.onInitFailed = onInitFail@{ error ->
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
            _status.value = UserApiStatus(
                status = false,
                message = error,
                apiInfo = apiInfo
            )
            _updateAlert.value = UserApiUpdateAlert(
                name = apiInfo.name,
                log = "初始化失败: $error",
                updateUrl = null,
                isError = true
            )
        }

        engine.onShowUpdateAlert = onAlert@{ log, updateUrl ->
            if (!isCurrentEngine()) return@onAlert
            android.util.Log.d("UserApi", "Update alert from ${apiInfo.name}: $log, url=$updateUrl")
            _updateAlert.value = UserApiUpdateAlert(
                name = apiInfo.name,
                log = log,
                updateUrl = updateUrl
            )
        }

        // Build script info bundle and load
        val bundle = Bundle().apply {
            putString("id", apiInfo.id)
            putString("name", apiInfo.name)
            putString("description", apiInfo.description)
            putString("version", apiInfo.version)
            putString("author", apiInfo.author)
            putString("homepage", apiInfo.homepage)
            putString("script", scriptsStore.getString(apiInfo.id, "") ?: "")
        }

        // Register engine BEFORE loadScript so fast HTTP requests / init callbacks
        // fired during script evaluation are not dropped, and atomically retire any old engine.
        loadTimeByApi[apiInfo.id] = loadStartTime
        val previousEngine = activeEngines.put(apiInfo.id, engine)
        if (previousEngine != null) {
            cancelPendingRequestsFor(previousEngine)
            previousEngine.destroy()
        }

        if (engine.loadScript(bundle)) {
            android.util.Log.d("UserApi", "loadApi: loadScript OK, waiting for init...")
            if (isCurrentEngine()) {
                registeredSourceIds[apiInfo.id] = sourceId
            } else {
                cancelPendingRequestsFor(engine)
                engine.destroy()
            }
        } else {
            android.util.Log.e("UserApi", "loadApi: loadScript FAILED for ${apiInfo.name}")
            if (activeEngines.remove(apiInfo.id, engine)) {
                loadTimeByApi.remove(apiInfo.id, loadStartTime)
                if (registeredSourceIds.remove(apiInfo.id, sourceId)) {
                    sourceRegistry.unregister(sourceId)
                }
            }
            cancelPendingRequestsFor(engine)
            engine.destroy()
        }
    }

    /**
     * Send an action to a loaded script (for musicUrl/lyric/pic queries).
     */
    fun sendAction(apiId: String, action: String, data: String): Boolean {
        return activeEngines[apiId]?.sendAction(action, data) ?: false
    }

    /**
     * Unload and destroy a script engine.
     */
    fun unloadApi(apiId: String) {
        val engine = activeEngines.remove(apiId) ?: return
        val sourceId = registeredSourceIds.remove(apiId)
        loadTimeByApi.remove(apiId)
        cancelPendingRequestsFor(engine)

        // Unregister from SourceRegistry
        sourceId?.let { sourceRegistry.unregister(it) }

        engine.destroy()
        if (_status.value.apiInfo?.id == apiId || activeEngines.isEmpty()) {
            _status.value = UserApiStatus(status = false)
        }
    }

    /**
     * Remove a user API completely.
     */
    fun removeApi(apiId: String) {
        unloadApi(apiId)
        _apiList.update { list -> list.filterNot { it.id == apiId } }
        saveApiList()
        scriptsStore.edit().remove(apiId).apply()
        if (getActiveId() == apiId) prefs.edit().remove("active_id").apply()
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

    /**
     * Get all loaded user API source IDs.
     */
    fun getActiveSourceIds(): List<String> = registeredSourceIds.values.toList()
    fun getActiveId(): String? = prefs.getString("active_id", null)
    fun setActiveId(id: String) = prefs.edit().putString("active_id", id).apply()

    /**
     * Check if a source ID is a user API.
     */
    fun isUserApiSource(sourceId: String): Boolean =
        sourceId.startsWith("user_api_")

    /**
     * Clean up all engines (call on app exit).
     */
    fun destroyAll() {
        activeEngines.keys.toList().forEach { unloadApi(it) }
        activeEngines.clear()
        registeredSourceIds.clear()
        pendingHttpRequests.values.forEach { it.job.cancel() }
        pendingHttpRequests.clear()
        loadTimeByApi.clear()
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
