package com.anistream.app.feature.websitehub.data

import java.net.URI

/** What the browser should do with a link the page tried to open. */
sealed interface WebsiteNavigation {
    /** Load in AniStream's WebView. */
    data class InApp(val url: String) : WebsiteNavigation

    /** Safe, explicitly user-confirmed hand-off to another Android app. */
    data class External(val url: String) : WebsiteNavigation

    /** Refuse and tell the user why. */
    data class Blocked(val message: String) : WebsiteNavigation
}

/**
 * The single gate every WebView navigation passes through.
 *
 * Only `http`/`https` are loaded in-app. A small allowlist of messaging
 * schemes (`mailto`, `tel`, `sms`) may be handed to Android after the user
 * confirms; `javascript:`, `file:`, `content:`, `intent:` and every other
 * scheme is refused outright so a page cannot reach local files, app
 * components or script execution through a crafted link.
 */
object WebsiteSecurityPolicy {

    val externalSchemes: Set<String> = setOf("mailto", "tel", "sms", "smsto")

    private val hardBlockedSchemes = setOf(
        "javascript", "file", "content", "intent", "data", "blob", "about",
        "chrome", "view-source", "jar", "ftp", "ftps", "ws", "wss",
        "android-app", "market"
    )

    fun decide(rawUrl: String): WebsiteNavigation {
        val scheme = runCatching { URI(rawUrl).scheme?.lowercase() }.getOrNull()
            ?: return WebsiteNavigation.Blocked("That link is not a valid web address.")

        if (scheme == "http" || scheme == "https") {
            return when (val address = WebsiteUrls.parse(rawUrl)) {
                is WebsiteAddress.Valid -> WebsiteNavigation.InApp(address.url)
                is WebsiteAddress.Invalid -> WebsiteNavigation.Blocked(address.reason)
            }
        }

        if (scheme in externalSchemes) {
            val target = runCatching { URI(rawUrl).schemeSpecificPart }.getOrNull()
            return if (target.isNullOrBlank()) {
                WebsiteNavigation.Blocked("That \"$scheme:\" link has no address to open.")
            } else {
                WebsiteNavigation.External(rawUrl)
            }
        }

        return WebsiteNavigation.Blocked(blockedMessage(scheme))
    }

    private fun blockedMessage(scheme: String): String = when (scheme) {
        "javascript" -> "Script links (javascript:) are blocked in AniStream."
        "file" -> "Local file links (file:) are blocked in AniStream."
        "content" -> "App content links (content:) are blocked in AniStream."
        "intent" -> "App-launch links (intent:) are blocked in AniStream."
        "data", "blob" -> "Inline data links are blocked in AniStream."
        "about" -> "Internal browser pages (about:) are blocked in AniStream."
        in hardBlockedSchemes -> "AniStream only opens http:// and https:// links."
        else -> "AniStream only opens http:// and https:// links."
    }
}
