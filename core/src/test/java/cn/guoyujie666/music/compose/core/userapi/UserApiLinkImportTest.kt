package cn.guoyujie666.music.compose.core.userapi

import cn.guoyujie666.music.compose.core.model.UserApiInfo
import java.io.ByteArrayInputStream
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class UserApiLinkImportTest {
    @Test fun onlyExplicitHttpLinksAndOriginalQueryAreAccepted() {
        val raw = "https://example.invalid/a.js?v=2&key=opaque"
        assertEquals(raw, validatedUserApiImportUrl("  $raw "))
        assertEquals("http://localhost:8765/source.js", validatedUserApiImportUrl("http://localhost:8765/source.js"))
        listOf("", "file:///tmp/script.js", "javascript:alert(1)", "https://", "https://user:pass@example.invalid/a.js").forEach {
            assertNull(it, validatedUserApiImportUrl(it))
        }
    }

    @Test fun boundedReadRejectsEmptyHtmlAndOversizedContent() = runTest {
        suspend fun bytes(text: String) = readUserApiScript(ByteArrayInputStream(text.toByteArray()))
        assertEquals("/* fixture */\nconst value = 1;", bytes("/* fixture */\nconst value = 1;"))
        assertEquals("const x = 1;", bytes("\uFEFFconst x = 1;"))
        for (input in listOf(" ", "<!DOCTYPE html><title>Not a script</title>")) {
            assertTrue(runCatching { bytes(input) }.isFailure)
        }
        assertTrue(runCatching {
            readUserApiScript(ByteArrayInputStream(ByteArray(MAX_USER_API_SCRIPT_BYTES + 1) { 65 }))
        }.isFailure)
        assertTrue(runCatching { readUserApiScript(ByteArrayInputStream(byteArrayOf(0xc3.toByte(), 0x28))) }.isFailure)
    }

    @Test fun newMetadataKeepsIdentityAndLocalPreferences() {
        val old = UserApiInfo("stable-id", "Before", description = "Old", author = "Author", version = "1", allowShowUpdateAlert = false)
        val candidate = updatedUserApiMetadata(old, """
            /**
             * @name After
             * @version 2
             */
            const x = 1;
        """.trimIndent())
        assertEquals("stable-id", candidate.id)
        assertEquals("After", candidate.name)
        assertEquals("2", candidate.version)
        assertEquals("Old", candidate.description)
        assertEquals("Author", candidate.author)
        assertFalse(candidate.allowShowUpdateAlert)
        assertNull(candidate.sources)
    }
}
