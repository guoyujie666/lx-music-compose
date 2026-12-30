package cn.guoyujie666.music.compose.core.music

import cn.guoyujie666.music.compose.core.model.KnownSources
import cn.guoyujie666.music.compose.core.model.OnlineSource
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Registry of all available music sources.
 *
 * Ported from src/utils/musicSdk/api-source-info.ts.
 * Sources can be built-in (kw, kg, tx, wy, mg) or user-defined (QuickJS-backed).
 */

data class SourceInfo(
    val id: OnlineSource,
    val name: String,
    val isEnabled: Boolean = true,
    val isUserSource: Boolean = false,
    val supportedActions: List<String> = emptyList()  // "musicUrl" | "lyric" | "pic"
)

@Singleton
class SourceRegistry @Inject constructor() {
    private val lock = Any()
    private val sources = LinkedHashMap<OnlineSource, MusicSource>()
    private val sourceInfoList = mutableListOf<SourceInfo>()

    fun register(source: MusicSource) = synchronized(lock) {
        val replaced = sources.put(source.sourceId, source)
        if (replaced is UserApiSource && replaced !== source) replaced.destroy()
        sourceInfoList.removeAll { it.id == source.sourceId }
        sourceInfoList.add(
            SourceInfo(
                id = source.sourceId,
                name = source.sourceName,
                isEnabled = source.isEnabled,
                isUserSource = source is UserApiSource,
                supportedActions = if (source is UserApiSource) {
                    source.apiInfo.sources?.values?.firstOrNull()?.actions ?: emptyList()
                } else {
                    listOf("musicUrl", "lyric", "pic")
                }
            )
        )
    }

    fun unregister(sourceId: OnlineSource) = synchronized(lock) {
        (sources.remove(sourceId) as? UserApiSource)?.destroy()
        sourceInfoList.removeAll { it.id == sourceId }
    }

    fun getSource(sourceId: OnlineSource): MusicSource? = synchronized(lock) { sources[sourceId] }

    fun getAllSources(): List<MusicSource> = synchronized(lock) { sources.values.toList() }

    fun getAllSourceInfos(): List<SourceInfo> = synchronized(lock) { sourceInfoList.toList() }

    fun getEnabledSources(): List<MusicSource> = synchronized(lock) {
        sources.values.filter { it.isEnabled }
    }

    fun getEnabledOnlineSources(): List<OnlineSource> = synchronized(lock) {
        sources.values.filter { it.isEnabled && it.sourceId != KnownSources.LOCAL }
            .map { it.sourceId }
    }

    /** Find a source by name (case-insensitive partial match) */
    fun findSourceByName(name: String): List<MusicSource> = synchronized(lock) {
        sources.values.filter { it.sourceName.contains(name, ignoreCase = true) }
    }

    val isEmpty: Boolean get() = synchronized(lock) { sources.isEmpty() }
    val count: Int get() = synchronized(lock) { sources.size }
}
