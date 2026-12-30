package cn.guoyujie666.music.compose.core.music.sources

import org.junit.Assert.assertEquals
import org.junit.Test

class SodaMobileSignerTest {
    @Test fun sm3StandardVector() {
        val digest = SodaMobileSigner.sm3("abc".toByteArray()).joinToString("") { "%02x".format(it.toInt() and 255) }
        assertEquals("66c7f0f462eeedd9d1f2d46bdc10e4e24167c4875cf2f7a2297da02b8f4ba8e0", digest)
    }

    @Test fun ladonMatchesCapturedHeader() {
        assertEquals("8jCDlavs3BHEkXYFIr0xSHqKzzO8zbqUhsAbLO4MjIFckGDs",
            SodaMobileSigner.ladon(1798606512, byteArrayOf(0xf2.toByte(), 0x30, 0x83.toByte(), 0x95.toByte())))
    }

    @Test fun argusMatchesIndependentFixedVector() {
        val query = "aid=8478&device_id=467720581219066&version_name=11.1.0&device_type=PJF110&os_version=14"
        assertEquals(
            "8oHziIAvoVfFQEfyxJMleg869pEsK/HAjZEBfb27CTfaT3R9NCMG/vpw8OMGR17Nu7e8aUzMLMlOOnL4ubQ2bskHhO63SqV/ywI+YIn5xJ/7ezkzDqcEWmTmFrYJy4sV0xpZVe9gvmHASMbPMyyoJbcik2EhhYg6cfXtXxrXADyLPr1QmzYS3eLnTjN7pAhhfS7igIRFjAnu1Hl/txmS1ie8u6QfocXGC/UBLY6VCdcLMksFFgpJuM6qKQLxlr6rXSA=",
            SodaMobileSigner.argus(query, "c2f0d049172c867d6100f1cb24ce221a", 1700000000, 123456789),
        )
    }
}
