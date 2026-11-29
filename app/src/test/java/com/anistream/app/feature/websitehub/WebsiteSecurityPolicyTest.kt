package com.anistream.app.feature.websitehub

import com.anistream.app.feature.websitehub.data.WebsiteNavigation
import com.anistream.app.feature.websitehub.data.WebsiteSecurityPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WebsiteSecurityPolicyTest {

    private fun blocked(url: String): WebsiteNavigation.Blocked =
        WebsiteSecurityPolicy.decide(url) as? WebsiteNavigation.Blocked
            ?: error("Expected $url to be blocked, got ${WebsiteSecurityPolicy.decide(url)}")

    @Test
    fun `https links load in the webview`() {
        assertEquals(
            WebsiteNavigation.InApp("https://example.com/page"),
            WebsiteSecurityPolicy.decide("https://example.com/page")
        )
    }

    @Test
    fun `http links load in the webview`() {
        assertEquals(
            WebsiteNavigation.InApp("http://example.com/"),
            WebsiteSecurityPolicy.decide("http://example.com")
        )
    }

    @Test
    fun `javascript links are blocked`() {
        assertTrue(blocked("javascript:alert(document.cookie)").message.contains("javascript:"))
    }

    @Test
    fun `file links are blocked`() {
        assertTrue(blocked("file:///data/local/tmp/secret").message.contains("file:"))
    }

    @Test
    fun `content provider links are blocked`() {
        assertTrue(blocked("content://media/external/images/1").message.contains("content:"))
    }

    @Test
    fun `intent links are blocked`() {
        assertTrue(blocked("intent://qr#Intent;scheme=zxing;end").message.contains("intent:"))
    }

    @Test
    fun `inline data links are blocked`() {
        assertTrue(blocked("data:text/html,<script>alert(1)</script>").message.isNotBlank())
        assertTrue(blocked("blob:https://example.com/1234").message.isNotBlank())
    }

    @Test
    fun `unknown schemes are blocked rather than handed to android`() {
        assertTrue(blocked("market://details?id=com.example").message.contains("http://"))
        assertTrue(blocked("ftp://example.com/file.iso").message.contains("http://"))
        assertTrue(blocked("chrome://settings").message.contains("http://"))
    }

    @Test
    fun `messaging schemes need confirmation`() {
        assertEquals(
            WebsiteNavigation.External("mailto:hello@example.com"),
            WebsiteSecurityPolicy.decide("mailto:hello@example.com")
        )
        assertEquals(
            WebsiteNavigation.External("tel:+15551234567"),
            WebsiteSecurityPolicy.decide("tel:+15551234567")
        )
        assertTrue(WebsiteSecurityPolicy.decide("sms:+15551234567") is WebsiteNavigation.External)
    }

    @Test
    fun `empty external targets are blocked`() {
        assertTrue(blocked("mailto:").message.isNotBlank())
    }

    @Test
    fun `malformed addresses are blocked`() {
        assertTrue(blocked("https://user:pass@example.com").message.contains("password"))
        assertTrue(blocked("not a url").message.isNotBlank())
    }

    @Test
    fun `about blank is blocked`() {
        assertTrue(blocked("about:blank").message.isNotBlank())
    }
}
