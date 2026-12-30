package cn.guoyujie666.music.compose.ui.modals

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cn.guoyujie666.music.compose.core.model.UserApiInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import cn.guoyujie666.music.compose.core.userapi.UserApiManager
import cn.guoyujie666.music.compose.core.userapi.UserApiUrlImportState
import cn.guoyujie666.music.compose.core.userapi.downloadUserApiScript
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
class UserApiViewModel @Inject constructor(
    private val apiManager: UserApiManager
) : ViewModel() {

    val apiList: StateFlow<List<UserApiInfo>> = apiManager.apiList
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    private val _activeId = MutableStateFlow<String?>(apiManager.getActiveId())
    val activeId: StateFlow<String?> = _activeId
    private val _initResults = MutableStateFlow<Map<String, String>>(emptyMap())
    val initResults: StateFlow<Map<String, String>> = _initResults
    private val _urlImportState = MutableStateFlow<UserApiUrlImportState>(UserApiUrlImportState.Idle)
    val urlImportState: StateFlow<UserApiUrlImportState> = _urlImportState

    init {
        // Watch real init status from UserApiManager — only track the active source
        viewModelScope.launch {
            apiManager.status.collect { status ->
                status.apiInfo?.let { api ->
                    // Only show status for the currently selected source
                    if (api.id == _activeId.value) {
                        if (status.status) {
                            _initResults.value = mapOf(api.id to "success")
                        } else {
                            _initResults.value = mapOf(api.id to "failed")
                        }
                    }
                }
            }
        }

        // Auto-init the saved active source on startup
        _activeId.value?.let { id ->
            val api = apiList.value.find { it.id == id }
            if (api != null) {
                viewModelScope.launch { apiManager.loadApi(api) }
            }
        }
    }

    fun isEnabled(id: String) = _activeId.value == id
    fun initStatus(id: String) = _initResults.value[id]

    fun selectSource(id: String) {
        if (_activeId.value == id) return  // Already active — skip
        _activeId.value = id
        _initResults.value = emptyMap()  // Clear all old statuses, only show current
        viewModelScope.launch { apiManager.switchToSource(id) }
    }

    fun removeApi(id: String) {
        if (_activeId.value == id) _activeId.value = null
        _initResults.value = _initResults.value - id
        apiManager.removeApi(id)
    }

    fun importScript(script: String) {
        val meta = parseHeader(script)
        apiManager.importApi(script, meta)
    }

    fun clearUrlImportState() {
        if (_urlImportState.value != UserApiUrlImportState.Loading) _urlImportState.value = UserApiUrlImportState.Idle
    }

    fun importFromUrl(url: String) {
        if (_urlImportState.value == UserApiUrlImportState.Loading) return
        _urlImportState.value = UserApiUrlImportState.Loading
        viewModelScope.launch {
            try {
                val download = downloadUserApiScript(url)
                apiManager.importApi(download.script, parseHeader(download.script), download.originalUrl).getOrThrow()
                _urlImportState.value = UserApiUrlImportState.Success
            } catch (cancelled: CancellationException) {
                _urlImportState.value = UserApiUrlImportState.Idle
                throw cancelled
            } catch (failure: Exception) {
                _urlImportState.value = UserApiUrlImportState.Failed(failure.message ?: "音源导入失败")
            }
        }
    }

    /** Parse the /* ... */ header comment from a user API script. */
    private fun parseHeader(script: String): UserApiInfo {
        val headerRegex = Regex("""/\*[*\s]*?([^*]+|\*+[^/])*?\*/""")
        val match = headerRegex.find(script.trimStart())
        val meta = mutableMapOf<String, String>()
        if (match != null) {
            Regex("""\*\s*@(\w+)\s+(.+)""").findAll(match.value).forEach { m ->
                meta[m.groupValues[1]] = m.groupValues[2].trim()
            }
        }
        val id = "user_api_${(100..999).random()}_${System.currentTimeMillis()}"
        return UserApiInfo(
            id = id,
            name = meta["name"]?.take(24) ?: "Untitled",
            description = meta["description"]?.take(36) ?: "",
            version = meta["version"] ?: "1.0.0",
            author = meta["author"] ?: "",
            homepage = meta["homepage"] ?: "",
            allowShowUpdateAlert = true
        )
    }
}
