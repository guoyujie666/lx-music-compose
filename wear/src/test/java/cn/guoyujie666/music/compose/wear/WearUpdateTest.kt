package cn.guoyujie666.music.compose.wear

import cn.guoyujie666.music.compose.wear.settings.REPOSITORY
import cn.guoyujie666.music.compose.wear.settings.WearUpdate
import cn.guoyujie666.music.compose.wear.settings.findWearUpdate
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class WearUpdateTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val release = """
        {"tag_name":"v2.0.5","prerelease":false,"draft":false,
         "body":"<!-- lx-wear 100004 0.2.2 -->\n修复播放",
         "assets":[{"name":"LX-Phone-universal.apk"},
                   {"name":"LX-Wear-universal.apk"},
                   {"name":"LX-Wear-arm64-v8a.apk","browser_download_url":"https://example.com/other.apk"}]}
    """.trimIndent()

    private fun check(response: String, installed: Long = 100003, abi: String = "arm64-v8a") =
        findWearUpdate(json, response, installed, listOf(abi))

    @Test fun usesWatchVersionAndOfficialApkForPreferredAbi() {
        val phoneOnly = release.replace("LX-Wear", "LX-Phone")
        val older = release.replace("100004", "100002")
        assertEquals(
            WearUpdate.Available("0.2.2", "修复播放", "$REPOSITORY/releases/download/v2.0.5/LX-Wear-arm64-v8a.apk"),
            check("[$phoneOnly,$older,$release]"),
        )
        val fallback = check("[$release]", abi = "armeabi-v7a") as WearUpdate.Available
        assertEquals("$REPOSITORY/releases/download/v2.0.5/LX-Wear-universal.apk", fallback.downloadUrl)
    }

    @Test fun neverOffersDowngradesOrSameBuild() {
        assertEquals(WearUpdate.Current, check("[$release]", 100004))
        assertEquals(WearUpdate.Current, check("[$release]", 100005))
    }

    @Test fun skipsMissingVersionsDraftsPreviewsAndForeignPaths() {
        assertEquals(WearUpdate.NoRelease, check("[]"))
        for (entry in listOf(
            release.replace("lx-wear", "unknown"),
            release.replace("false", "true"),
            release.replaceFirst("false", "true"),
            release.replace("v2.0.5", "v2/../../../other"),
            release.replace("LX-Wear", "LX-Phone"),
        )) {
            assertEquals(WearUpdate.NoRelease, check("[$entry]"))
        }
    }
}
