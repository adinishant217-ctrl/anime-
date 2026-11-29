package com.anistream.app.feature.websitehub

import com.anistream.app.feature.websitehub.data.WebsiteAddress
import com.anistream.app.feature.websitehub.data.WebsiteUrls
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WebsiteUrlsTest {

    private fun valid(input: String): WebsiteAddress.Valid =
        WebsiteUrls.parse(input) as? WebsiteAddress.Valid
            ?: error("Expected $input to be valid, got ${WebsiteUrls.parse(input)}")

    private fun invalid(input: String): WebsiteAddress.Invalid =
        WebsiteUrls.parse(input) as? WebsiteAddress.Invalid
            ?: error("Expected $input to be rejected")

    @Test
    fun `bare domain defaults to https`() {
        val address = valid("example.com")
        assertEquals("https://example.com/", address.url)
        assertEquals("https", address.scheme)
        assertEquals("example.com", address.host)
        assertTrue(address.isSecure)
    }

    @Test
    fun `http is kept and marked insecure`() {
        val address = valid("http://example.com/watch?ep=1")
        assertEquals("http://example.com/watch?ep=1", address.url)
        assertEquals("http", address.scheme)
        assertTrue(!address.isSecure)
    }

    @Test
    fun `scheme and host are normalised`() {
        val address = valid("HTTPS://WWW.Example.COM/Path")
        assertEquals("https://www.example.com/Path", address.url)
        assertEquals("www.example.com", address.host)
    }

    @Test
    fun `fragment and query survive normalisation`() {
        assertEquals(
            "https://example.com/a/b?q=1#top",
            valid("example.com/a/b?q=1#top").url
        )
    }

    @Test
    fun `host and port input is accepted`() {
        assertEquals("https://example.com:8080/", valid("example.com:8080").url)
        assertEquals("https://localhost:3000/", valid("localhost:3000").url)
    }

    @Test
    fun `international domain is converted to ascii`() {
        assertEquals("https://xn--mnchen-3ya.de/", valid("münchen.de").url)
    }

    @Test
    fun `blocked schemes are rejected with an explanation`() {
        listOf(
            "javascript:alert(1)",
            "file:///sdcard/secret.txt",
            "content://com.example.provider/item",
            "intent://scan#Intent;scheme=zxing;end",
            "data:text/html,<h1>hi</h1>",
            "about:blank"
        ).forEach { input ->
            val error = invalid(input)
            assertTrue("${error.reason} for $input", error.reason.isNotBlank())
        }
    }

    @Test
    fun `javascript rejection names the scheme`() {
        assertTrue(invalid("javascript:alert(1)").reason.contains("javascript:"))
        assertTrue(invalid("file:///etc/hosts").reason.contains("file:"))
    }

    @Test
    fun `unknown schemes are rejected`() {
        assertTrue(invalid("ftp://example.com/file.iso").reason.contains("http://"))
        assertTrue(invalid("mailto:hello@example.com").reason.contains("http://"))
    }

    @Test
    fun `credentials in the address are rejected`() {
        assertTrue(invalid("https://user:secret@example.com").reason.contains("password"))
    }

    @Test
    fun `empty input, spaces and overlong addresses are rejected`() {
        assertTrue(invalid("").reason.isNotBlank())
        assertTrue(invalid("   ").reason.isNotBlank())
        assertTrue(invalid("not a url").reason.contains("spaces"))
        assertTrue(invalid("https://example.com/" + "a".repeat(WebsiteUrls.MAX_LENGTH)).reason.contains("too long"))
    }

    @Test
    fun `addresses without a host are rejected`() {
        assertTrue(invalid("https://").reason.isNotBlank())
        assertTrue(invalid("https:///path").reason.isNotBlank())
    }

    @Test
    fun `invalid port is rejected`() {
        assertTrue(invalid("https://example.com:99999").reason.isNotBlank())
    }
}
