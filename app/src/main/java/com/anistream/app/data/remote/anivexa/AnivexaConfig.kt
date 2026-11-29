package com.anistream.app.data.remote.anivexa

import com.anistream.app.core.common.ApiException

/**
 * Normalizes the user's Anivexa deployment address into a Retrofit-friendly
 * base URL.
 *
 * Anivexa is self-hosted (`node server.js`, default port 4000) and publishes no
 * public deployment, so the app cannot hard-code a host that is guaranteed to
 * exist. The default points at the Android emulator's loopback alias for the
 * developer machine, which is where the documented `npm start` server listens.
 */
object AnivexaConfig {

    /** Clear transport mistake vs. "not configured"; the UI can explain either. */
    fun normalizeBaseUrl(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val withScheme = if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            trimmed
        } else {
            "https://$trimmed"
        }
        val parsed = runCatching { java.net.URI(withScheme) }.getOrNull() ?: return null
        if (parsed.scheme !in setOf("http", "https")) return null
        if (parsed.host.isNullOrBlank()) return null
        return withScheme.trimEnd('/') + "/"
    }

    fun requireBaseUrl(raw: String): String = normalizeBaseUrl(raw)
        ?: throw ApiException(
            "No Anivexa API address is configured. Add your Anivexa server URL in Settings."
        )

    /**
     * Providers are named exactly as Anivexa names them. The list is ordered:
     * the first provider that returns episodes for a title supplies the
     * canonical numbering, so two providers' episode numbers are never mixed.
     *
     * `pahenime` and `animeheaven` were the two providers that answered during
     * verification (see docs/ANIVEXA_MIGRATION.md); the rest are used only as a
     * fallback when neither has a title.
     */
    val PRIMARY_PROVIDERS: List<String> = listOf("pahenime", "animeheaven")

    val FALLBACK_PROVIDERS: List<String> = listOf(
        "animenosub",
        "anikoto",
        "animegg",
        "anizone",
        "aniwaves",
        "animedunya",
        "animeonsen",
        "anipm"
    )

    fun episodesUrl(baseUrl: String, providers: List<String>, anilistId: Int): String =
        "${requireBaseUrl(baseUrl)}episodes/${providers.joinToString("/")}/$anilistId?map=false"

    fun allEpisodesUrl(baseUrl: String, anilistId: Int): String =
        "${requireBaseUrl(baseUrl)}episodes/$anilistId"
}
