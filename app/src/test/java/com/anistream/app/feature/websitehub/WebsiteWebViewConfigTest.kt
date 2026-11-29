package com.anistream.app.feature.websitehub

import android.content.Context
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.test.core.app.ApplicationProvider
import com.anistream.app.feature.websitehub.data.WebsiteWebViewConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class WebsiteWebViewConfigTest {

    private fun configuredWebView(): WebView {
        val context = ApplicationProvider.getApplicationContext<Context>()
        return WebView(context).apply { WebsiteWebViewConfig.applyTo(this) }
    }

    @Test
    fun `browser features are enabled for ordinary websites`() {
        val settings = configuredWebView().settings
        assertTrue(settings.javaScriptEnabled)
        assertTrue(settings.domStorageEnabled)
    }

    @Test
    fun `file and content access stay disabled`() {
        val settings = configuredWebView().settings
        assertFalse(settings.allowFileAccess)
        assertFalse(settings.allowContentAccess)
        assertFalse(settings.allowFileAccessFromFileURLs)
        assertFalse(settings.allowUniversalAccessFromFileURLs)
    }

    @Test
    fun `pages cannot open windows or scripts on their own`() {
        val settings = configuredWebView().settings
        assertFalse(settings.javaScriptCanOpenWindowsAutomatically)
        assertFalse(settings.supportMultipleWindows())
    }

    @Test
    fun `mixed content is never allowed`() {
        val settings = configuredWebView().settings
        assertEquals(WebSettings.MIXED_CONTENT_NEVER_ALLOW, settings.mixedContentMode)
    }
}
