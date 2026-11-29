package com.anistream.app.data.remote

import kotlinx.serialization.json.Json

internal fun defaultApiJson(): Json = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
}

internal fun apiHttpMessage(code: Int): String = when (code) {
    403 -> "The metadata provider blocked requests from this network (403). Try again later."
    404 -> "The metadata provider has no record for that title (404)."
    429 -> "The metadata provider is rate limiting requests (429). Wait a moment, then retry."
    in 500..599 -> "The metadata provider is unavailable right now ($code). Try again shortly."
    else -> "The metadata provider returned HTTP $code."
}
