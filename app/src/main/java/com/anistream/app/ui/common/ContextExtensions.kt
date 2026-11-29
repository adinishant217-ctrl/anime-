package com.anistream.app.ui.common

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri

fun Context.findActivity(): Activity? {
    var context = this
    while (context is ContextWrapper) {
        if (context is Activity) return context
        context = context.baseContext
    }
    return null
}

/**
 * Opens a provider's own page in the user's browser. AniStream never loads or
 * embeds third-party player pages here: the provider's own app or site handles
 * authentication, licensing and playback.
 */
fun Context.openExternalUrl(url: String): Boolean = runCatching {
    val scheme = Uri.parse(url).scheme?.lowercase()
    if (scheme != "http" && scheme != "https") return@runCatching false
    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    true
}.getOrDefault(false)

