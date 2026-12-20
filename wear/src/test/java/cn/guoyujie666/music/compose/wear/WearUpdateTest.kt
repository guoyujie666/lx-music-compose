package cn.guoyujie666.music.compose.wear

import cn.guoyujie666.music.compose.core.update.REPOSITORY
import cn.guoyujie666.music.compose.core.update.ReleaseTarget
import cn.guoyujie666.music.compose.core.update.ReleaseUpdate
import cn.guoyujie666.music.compose.core.update.findReleaseUpdate
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class WearUpdateTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val release = """
        {"tag_name":"v2.0.1","prerelease":false,"draft":false,
         "body":"<!-- lx-wear 100004 2.0.1 -->\n修复播放",
         "assets":[{"name":"LX-Phone-universal.apk"},
                   {"name":"LX-Wear-universal.apk"},
                   {"name":"LX-Wear-arm64-v8a.apk","browser_download_url":"https://example.com/other.apk"}]}
    """.trimIndent()

    private fun check(response: String, installed: Long = 100003, abi: String = "arm64-v8a") =
        findReleaseUpdate(json, response, installed, listOf(abi), ReleaseTarget.Wear)

    @Test fun usesWatchVersionAndOfficialApkForPreferredAbi() {
        val phoneOnly = release.replace("LX-Wear", "LX-Phone")
        val older = release.replace("100004", "100002")
        assertEquals(
            ReleaseUpdate.Available("2.0.1", "修复播放", "$REPOSITORY/releases/download/v2.0.1/LX-Wear-arm64-v8a.apk", 100004),
            check("[$phoneOnly,$older,$release]"),
        )
        val fallback = check("[$release]", abi = "armeabi-v7a") as ReleaseUpdate.Available
        assertEquals("$REPOSITORY/releases/download/v2.0.1/LX-Wear-universal.apk", fallback.downloadUrl)
    }

    @Test fun neverOffersDowngradesOrSameBuild() {
        assertEquals(ReleaseUpdate.Current, check("[$release]", 100004))
        assertEquals(ReleaseUpdate.Current, check("[$release]", 100005))
    }

    @Test fun skipsMissingVersionsDraftsPreviewsAndForeignPaths() {
        assertEquals(ReleaseUpdate.NoRelease, check("[]"))
        for (entry in listOf(
            release.replace("lx-wear", "unknown"),
            release.replace("false", "true"),
            release.replaceFirst("false", "true"),
            release.replace("v2.0.1", "v2/../../../other"),
            release.replace("LX-Wear", "LX-Phone"),
        )) {
            assertEquals(ReleaseUpdate.NoRelease, check("[$entry]"))
        }
    }
}
