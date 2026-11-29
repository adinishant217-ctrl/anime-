package com.anistream.app.feature.websitehub.model

import kotlinx.serialization.Serializable

/**
 * A website the user chose to keep in the hub.
 *
 * [url] is the canonical address from [com.anistream.app.feature.websitehub.data.WebsiteUrls],
 * so the same page can never be saved twice under different spellings.
 */
@Serializable
data class SavedWebsite(
    val url: String,
    val name: String,
    val faviconUrl: String? = null,
    val savedAt: Long = 0L
)

/** One entry of the hub's recently visited list, newest first. */
@Serializable
data class RecentWebsite(
    val url: String,
    val name: String,
    val faviconUrl: String? = null,
    val visitedAt: Long = 0L
)

/**
 * Naming and icon rules for websites.
 *
 * Only the site's own origin is used: AniStream never asks a third-party icon
 * service about the pages a user visits.
 */
object WebsiteIdentity {

    private val SECURE_PREFIX = Regex("^[a-zA-Z][a-zA-Z0-9+.\\-]*://")

    /** `https://www.example.co.uk/path` -> `example.co.uk`. */
    fun host(url: String): String = runCatching {
        val parsed = java.net.URL(url)
        val host = parsed.host.lowercase().removePrefix("www.")
        host.ifBlank { url }
    }.getOrDefault(url)

    /**
     * A readable label used until the page reports its own title:
     * `www.my-anime-site.com` -> `My Anime Site`.
     */
    fun displayName(url: String): String {
        val host = host(url)
        val label = host.substringBefore('.').replace('-', ' ').replace('_', ' ')
        if (label.isBlank()) return host
        return label.split(' ')
            .filter { it.isNotBlank() }
            .joinToString(" ") { word -> word.replaceFirstChar { it.uppercase() } }
            .ifBlank { host }
    }

    /** The site's own favicon at its origin, or null when the address is unusable. */
    fun faviconUrl(url: String): String? = runCatching {
        if (!SECURE_PREFIX.containsMatchIn(url) && !url.startsWith("http")) return null
        val parsed = java.net.URL(url)
        val scheme = parsed.protocol.lowercase()
        if (scheme != "http" && scheme != "https") return null
        val host = parsed.host
        if (host.isBlank()) return null
        val port = if (parsed.port == -1) "" else ":${parsed.port}"
        "$scheme://$host$port/favicon.ico"
    }.getOrNull()
}
