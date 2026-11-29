package com.anistream.app.feature.websitehub.data

import android.os.Build
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebView

/**
 * Every WebView setting AniStream's browser relies on, in one auditable place.
 *
 * The defaults of [WebSettings] are not all safe for arbitrary websites, so the
 * unsafe ones are switched off explicitly rather than left to the platform:
 * no file or content access, no file-URL privileges, no script-created
 * windows, no JavaScript bridge, mixed content blocked, and Safe Browsing on
 * where the platform supports it.
 */
object WebsiteWebViewConfig {

    fun applyTo(webView: WebView) {
        val settings = webView.settings

        // The browser experience needs page scripts and per-origin storage for
        // normal sites and their sign-in flows.
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
        settings.setSupportZoom(true)

        // AniStream never exposes native code or local files to a website.
        settings.javaScriptCanOpenWindowsAutomatically = false
        settings.setSupportMultipleWindows(false)
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.allowFileAccessFromFileURLs = false
        settings.allowUniversalAccessFromFileURLs = false
        settings.setGeolocationEnabled(false)
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW

        // A page may not trigger downloads or debug bridges on its own. Both of
        // these are best-effort hardening flags, so a platform that rejects
        // them must not break browsing.
        runCatching { WebView.setWebContentsDebuggingEnabled(false) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { settings.safeBrowsingEnabled = true }
        }

        // Ordinary cookie/session handling so signed-in sites work; the user
        // can erase this data from the hub at any time.
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(webView, true)
        }
    }
}
