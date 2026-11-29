package com.anistream.app.feature.websitehub.data

import java.net.IDN
import java.net.URL

/**
 * Result of turning typed text into an address AniStream is allowed to open.
 */
sealed interface WebsiteAddress {
    /** A canonical `http`/`https` address, ready for the WebView. */
    data class Valid(
        val url: String,
        val scheme: String,
        val host: String
    ) : WebsiteAddress {
        val isSecure: Boolean get() = scheme == "https"
    }

    /** Human-readable explanation of why the input cannot be opened. */
    data class Invalid(val reason: String) : WebsiteAddress
}

/**
 * Validates and normalises website addresses.
 *
 * The hub is a browser for web pages only: `http` and `https` are the only
 * schemes that ever reach the WebView, and everything else is rejected here
 * with an explanation instead of being quietly forwarded to Android.
 *
 * This object is deliberately free of Android dependencies so the rules can be
 * unit tested on the JVM.
 */
object WebsiteUrls {

    const val MAX_LENGTH = 2048

    private val ALLOWED_SCHEMES = setOf("http", "https")

    private val SCHEME_PREFIX = Regex("^([a-zA-Z][a-zA-Z0-9+.\\-]*):")

    private val HOST_LABEL = Regex("^([a-z0-9_]([a-z0-9_-]{0,61}[a-z0-9_])?)(\\.[a-z0-9_]([a-z0-9_-]{0,61}[a-z0-9_])?)*$")

    /**
     * Schemes that must never be handed to a WebView or an Intent. Kept here so
     * the rejection message can name the scheme the user actually typed.
     */
    private val BLOCKED_SCHEMES = setOf(
        "javascript", "file", "content", "intent", "data", "blob", "about",
        "chrome", "view-source", "jar", "ftp", "ftps", "ws", "wss",
        "android-app", "market", "tel", "mailto", "sms", "smsto"
    )

    fun parse(raw: String): WebsiteAddress {
        val input = raw.trim()
        if (input.isEmpty()) return WebsiteAddress.Invalid("Enter a website address to open.")
        if (input.length > MAX_LENGTH) {
            return WebsiteAddress.Invalid("That address is too long (over $MAX_LENGTH characters).")
        }
        if (input.any { it.isWhitespace() || it.isISOControl() }) {
            return WebsiteAddress.Invalid("Website addresses cannot contain spaces.")
        }

        val candidate = when (val scheme = schemeOf(input)) {
            null -> "https://$input"
            in ALLOWED_SCHEMES -> input
            else -> {
                // "example.com:8080" is a host and a port, not a scheme.
                if (looksLikeBareHost(scheme)) "https://$input" else return unsupported(scheme)
            }
        }

        val parsed = runCatching { URL(toAsciiAuthority(candidate)) }.getOrNull()
            ?: return WebsiteAddress.Invalid("That address is not a valid URL.")
        val scheme = parsed.protocol.lowercase()
        if (scheme !in ALLOWED_SCHEMES) return unsupported(scheme)
        if (!parsed.userInfo.isNullOrBlank()) {
            return WebsiteAddress.Invalid(
                "Addresses that contain a username or password are not supported."
            )
        }

        val host = normaliseHost(parsed.host)
        if (host.isEmpty() || !isValidHost(host)) {
            return WebsiteAddress.Invalid("That address needs a domain name, for example example.com.")
        }

        val port = parsed.port
        if (port != -1 && port !in 1..65535) {
            return WebsiteAddress.Invalid("That port number is not valid.")
        }

        val path = parsed.path.ifEmpty { "/" }
        val query = parsed.query?.let { "?$it" }.orEmpty()
        val fragment = parsed.ref?.let { "#$it" }.orEmpty()
        val portPart = if (port == -1) "" else ":$port"

        return WebsiteAddress.Valid(
            url = "$scheme://$host$portPart$path$query$fragment",
            scheme = scheme,
            host = host
        )
    }

    private fun schemeOf(input: String): String? =
        SCHEME_PREFIX.find(input)?.groupValues?.get(1)?.lowercase()

    /**
     * Converts a non-ASCII host to its punycode form before the URL is parsed.
     * The platform parser is not consistent about IDN hosts, and the canonical
     * address AniStream stores should be ASCII either way.
     */
    private fun toAsciiAuthority(candidate: String): String {
        val schemeEnd = candidate.indexOf("://")
        if (schemeEnd < 0) return candidate
        val authorityStart = schemeEnd + 3
        val authorityEnd = candidate.indexOfAny(
            charArrayOf('/', '?', '#'),
            startIndex = authorityStart
        ).let { if (it < 0) candidate.length else it }
        val authority = candidate.substring(authorityStart, authorityEnd)
        if (authority.all { it.code < 128 }) return candidate

        val userInfo = authority.substringBeforeLast('@', missingDelimiterValue = "")
        val hostPort = if (userInfo.isEmpty()) authority else authority.substringAfterLast('@')
        val host = hostPort.substringBefore(':').trim('[', ']')
        val portPart = if (hostPort.contains(':')) ":" + hostPort.substringAfter(':') else ""
        val asciiHost = runCatching { IDN.toASCII(host) }.getOrDefault(host)
        val asciiAuthority = (if (userInfo.isEmpty()) "" else "$userInfo@") + asciiHost + portPart
        return candidate.substring(0, authorityStart) + asciiAuthority + candidate.substring(authorityEnd)
    }

    /**
     * True when the text before the colon is actually a hostname such as
     * `example.com` or `localhost`, which Android users type as `host:port`.
     */
    private fun looksLikeBareHost(prefix: String): Boolean {
        if (prefix.contains('+')) return false
        return prefix.contains('.') || prefix == "localhost"
    }

    private fun unsupported(scheme: String): WebsiteAddress.Invalid {
        val message = if (scheme in BLOCKED_SCHEMES) {
            "\"$scheme:\" links are blocked. Enter an http:// or https:// address."
        } else {
            "AniStream only opens http:// and https:// addresses."
        }
        return WebsiteAddress.Invalid(message)
    }

    private fun normaliseHost(host: String): String {
        if (host.startsWith("[")) return host.lowercase() // IPv6 literal
        val ascii = runCatching { IDN.toASCII(host) }.getOrDefault(host)
        return ascii.lowercase().trim('.')
    }

    private fun isValidHost(host: String): Boolean {
        if (host.startsWith("[") && host.endsWith("]")) return true
        return HOST_LABEL.matches(host)
    }
}
