package cn.guoyujie666.music.compose.core.userapi

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import cn.guoyujie666.music.compose.core.event.EventBus
import cn.guoyujie666.music.compose.core.model.UserApiInfo
import cn.guoyujie666.music.compose.core.music.SourceRegistry
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class UserApiOriginalLinkPersistenceTest {
    @Test fun onlyLinkImportsKeepLocalProvenanceThroughReloadAndDeletion() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val http = HttpClient(OkHttp)
        val first = UserApiManager(context, EventBus(), SourceRegistry(), http)
        try {
            assertTrue(first.importApi("const x = 1;", UserApiInfo("linked", "Linked"), "https://example.invalid/source.js?secret=private").isSuccess)
            assertTrue(first.importApi("const x = 1;", UserApiInfo("file", "File", homepage = "https://example.invalid/source.js")).isSuccess)
            assertTrue(first.hasOriginalImportUrl("linked"))
            assertFalse(first.hasOriginalImportUrl("file"))
            assertTrue(first.importApi("const x = 1;", UserApiInfo("invalid", "Invalid"), "file:///source.js").isFailure)
            val restored = UserApiManager(context, EventBus(), SourceRegistry(), http)
            try {
                assertTrue(restored.hasOriginalImportUrl("linked"))
                assertFalse(restored.hasOriginalImportUrl("file"))
                assertEquals(listOf("linked", "file"), restored.apiList.value.map { it.id })
                // Provenance is private local state, not included in sync-facing metadata.
                assertFalse(restored.apiList.value.toString().contains("secret=private"))
                restored.removeApi("linked")
                assertFalse(restored.hasOriginalImportUrl("linked"))
            } finally { restored.destroyAll() }
        } finally {
            first.destroyAll()
            http.close()
        }
    }
}
