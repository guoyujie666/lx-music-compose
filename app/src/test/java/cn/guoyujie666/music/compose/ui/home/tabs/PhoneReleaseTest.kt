package cn.guoyujie666.music.compose.ui.home.tabs

import cn.guoyujie666.music.compose.core.update.REPOSITORY
import cn.guoyujie666.music.compose.core.update.ReleaseTarget
import cn.guoyujie666.music.compose.core.update.ReleaseUpdate
import cn.guoyujie666.music.compose.core.update.findReleaseUpdate
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class PhoneReleaseTest {
    private val body = """
        [{"tag_name":"v2.0.2","prerelease":false,"draft":false,
          "body":"<!-- lx-phone 100005 2.0.2 -->\n<!-- lx-wear 100008 2.0.4 -->\n更新内容",
          "assets":[{"name":"LX-Wear-arm64-v8a.apk"},{"name":"LX-Phone-universal.apk"},
                    {"name":"LX-Phone-arm64-v8a.apk","size":12345,"digest":"sha256:abc","browser_download_url":"https://other.invalid/apk"}]}]
    """.trimIndent()

    private fun check(payload: String = body, code: Long = 100004, abi: String = "arm64-v8a") =
        findReleaseUpdate(Json { ignoreUnknownKeys = true }, payload, code, listOf(abi), ReleaseTarget.Phone)

    @Test fun picksPhoneBuildAndOfficialDownloadLink() {
        assertEquals(
            ReleaseUpdate.Available("2.0.2", "更新内容", "$REPOSITORY/releases/download/v2.0.2/LX-Phone-arm64-v8a.apk", 100005, 12345, "sha256:abc"),
            check(),
        )
        assertEquals(
            "$REPOSITORY/releases/download/v2.0.2/LX-Phone-universal.apk",
            (check(abi = "x86") as ReleaseUpdate.Available).downloadUrl,
        )
        assertEquals(ReleaseUpdate.Current, check(code = 100005))
        assertEquals(ReleaseUpdate.Current, check(code = 100006))
    }

    @Test fun ignoresIncompatibleReleases() {
        for (invalid in listOf(
            "[]", body.replace("lx-phone", "lx-wear"), body.replace("LX-Phone", "LX-Wear"),
            body.replace("v2.0.2", "v../../"), body.replace("false", "true"),
        )) assertEquals(ReleaseUpdate.NoRelease, check(invalid))
    }
}
