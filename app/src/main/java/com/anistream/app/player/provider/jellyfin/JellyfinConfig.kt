package com.anistream.app.player.provider.jellyfin

import java.net.URI

/**
 * Connection details for a Jellyfin media server the user owns or is allowed to
 * use. Jellyfin publishes an official OpenAPI specification at
 * https://api.jellyfin.org and is designed to be driven by third-party clients,
 * so streaming an episode from it is an authorized use of the user's own
 * library.
 *
 * The API key is created by the user in the Jellyfin dashboard
 * (Dashboard -> API Keys). AniStream never asks for the account password.
 */
data class JellyfinConfig(
    val serverUrl: String,
    val apiKey: String
) {
    val isComplete: Boolean get() = serverUrl.isNotBlank() && apiKey.isNotBlank()

    /** Base URL without a trailing slash, or null when it is not a usable http(s) origin. */
    val baseUrl: String? get() = normalizeServerUrl(serverUrl)

    val authHeaders: Map<String, String>
        get() = mapOf(
            "Authorization" to "MediaBrowser Token=\"$apiKey\"",
            "Accept" to "application/json"
        )

    companion object {
        /**
         * Returns the configured connection whenever both fields are filled, even
         * if the address is malformed: the provider then reports that specific
         * problem instead of a generic "no provider" message.
         */
        fun from(serverUrl: String?, apiKey: String?): JellyfinConfig? {
            val config = JellyfinConfig(serverUrl.orEmpty().trim(), apiKey.orEmpty().trim())
            return config.takeIf { it.isComplete }
        }
    }
}

/**
 * Accepts `host:8096`, `http://host:8096/` and `https://media.example.com/jellyfin`
 * and returns an origin-style base URL without a trailing slash.
 */
fun normalizeServerUrl(raw: String): String? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null
    val withScheme = if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
        trimmed
    } else {
        // Self-hosted servers are commonly local; plain http keeps TLS out of the way.
        "http://$trimmed"
    }
    val uri = runCatching { URI(withScheme) }.getOrNull() ?: return null
    if (uri.host.isNullOrBlank()) return null
    if (uri.scheme != "http" && uri.scheme != "https") return null
    val path = uri.path.orEmpty().trimEnd('/')
    val port = if (uri.port > 0) ":${uri.port}" else ""
    return "${uri.scheme}://${uri.host}$port$path"
}
