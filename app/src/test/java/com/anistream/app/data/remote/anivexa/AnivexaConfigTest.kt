package com.anistream.app.data.remote.anivexa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AnivexaConfigTest {

    @Test
    fun `a trailing slash is added once`() {
        assertEquals("http://10.0.2.2:4000/", AnivexaConfig.normalizeBaseUrl("http://10.0.2.2:4000"))
        assertEquals("http://10.0.2.2:4000/", AnivexaConfig.normalizeBaseUrl("http://10.0.2.2:4000/"))
        assertEquals(
            "https://anivexa.example.test/api/",
            AnivexaConfig.normalizeBaseUrl("https://anivexa.example.test/api///")
        )
    }

    @Test
    fun `a host without a scheme defaults to https`() {
        assertEquals(
            "https://anivexa.example.test/",
            AnivexaConfig.normalizeBaseUrl("  anivexa.example.test  ")
        )
    }

    @Test
    fun `blank and malformed addresses are rejected`() {
        assertNull(AnivexaConfig.normalizeBaseUrl(""))
        assertNull(AnivexaConfig.normalizeBaseUrl("   "))
        assertNull(AnivexaConfig.normalizeBaseUrl("ftp://example.test/"))
        assertNull(AnivexaConfig.normalizeBaseUrl("https://"))
    }

    @Test
    fun `episode URLs use the filtered route and skip mapping`() {
        val url = AnivexaConfig.episodesUrl(
            baseUrl = "http://10.0.2.2:4000",
            providers = listOf("pahenime", "animeheaven"),
            anilistId = 16498
        )

        assertEquals(
            "http://10.0.2.2:4000/episodes/pahenime/animeheaven/16498?map=false",
            url
        )
    }

    @Test
    fun `an unconfigured address fails with an actionable message`() {
        val error = runCatching { AnivexaConfig.requireBaseUrl("") }.exceptionOrNull()!!
        assertTrue(error.message!!.contains("Settings"))
    }
}
