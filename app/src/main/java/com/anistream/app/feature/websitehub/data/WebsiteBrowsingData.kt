package com.anistream.app.feature.websitehub.data

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewDatabase

/**
 * The web half of "clear browsing data".
 *
 * Saved sites and recent visits live in [WebsiteRepository]; cookies, site
 * storage and the HTTP cache live inside WebView and have to be cleared through
 * its own APIs. This removes them for every site the hub has opened.
 */
object WebsiteBrowsingData {

    fun clearWebViewData(context: Context) {
        runCatching {
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
        }
        runCatching { WebStorage.getInstance().deleteAllData() }
        @Suppress("DEPRECATION")
        runCatching { WebViewDatabase.getInstance(context).clearFormData() }
        runCatching {
            // Cache clearing needs a WebView instance; it is created and
            // destroyed immediately without loading anything.
            WebView(context.applicationContext).apply {
                clearCache(true)
                clearHistory()
                destroy()
            }
        }
    }
}
