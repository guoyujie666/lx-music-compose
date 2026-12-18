package cn.guoyujie666.music.compose.wear.settings

import android.content.Context
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

private const val PROJECT = "guoyujie666/lx-music-compose"
internal const val REPOSITORY = "https://github.com/$PROJECT"
private const val RELEASES = "https://api.github.com/repos/$PROJECT/releases"
private val versionMarker = Regex("""<!-- lx-wear (\d+) ([a-zA-Z0-9.+_-]+) -->""")
private val safeTag = Regex("""v[a-zA-Z0-9.+_-]+""")

internal sealed interface WearUpdate {
    data object Checking : WearUpdate
    data object Failed : WearUpdate
    data object NoRelease : WearUpdate
    data object Current : WearUpdate
    data class Available(val version: String, val notes: String, val downloadUrl: String) : WearUpdate
}

@Serializable
private data class Release(
    val tag_name: String,
    val body: String? = null,
    val draft: Boolean,
    val prerelease: Boolean,
    val assets: List<Asset>,
)

@Serializable
private data class Asset(val name: String)

internal class WearUpdateChecker @Inject constructor(
    @ApplicationContext private val context: Context,
    private val http: HttpClient,
    private val json: Json,
) {
    suspend fun check(useProxy: Boolean): WearUpdate = withContext(Dispatchers.IO) {
        val installed = context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode
        withTimeoutOrNull(12_000L) {
            val url = if (useProxy) "https://gh-proxy.com/$RELEASES" else RELEASES
            val response = http.get(url)
            if (!response.status.isSuccess()) return@withTimeoutOrNull WearUpdate.Failed
            findWearUpdate(json, response.bodyAsText(), installed, Build.SUPPORTED_ABIS.toList())
        } ?: WearUpdate.Failed
    }
}

// Only use the repository's own APK paths, even when metadata is fetched via a proxy.
internal fun findWearUpdate(json: Json, body: String, installed: Long, abis: List<String>): WearUpdate {
    val packages = (abis + "universal").map { "LX-Wear-$it.apk" }
    val releases = json.decodeFromString<List<Release>>(body)
    val candidates = releases.mapNotNull { release ->
        if (release.draft || release.prerelease || !safeTag.matches(release.tag_name)) return@mapNotNull null
        val apk = packages.firstOrNull { name -> release.assets.any { it.name == name } } ?: return@mapNotNull null
        val text = release.body.orEmpty()
        val marker = versionMarker.find(text) ?: return@mapNotNull null
        val code = marker.groupValues[1].toLongOrNull() ?: return@mapNotNull null
        code to WearUpdate.Available(
            version = marker.groupValues[2],
            notes = text.removeRange(marker.range).trim(),
            downloadUrl = "$REPOSITORY/releases/download/${release.tag_name}/$apk",
        )
    }
    val (code, update) = candidates.maxByOrNull { it.first } ?: return WearUpdate.NoRelease
    return if (code > installed) update else WearUpdate.Current
}
