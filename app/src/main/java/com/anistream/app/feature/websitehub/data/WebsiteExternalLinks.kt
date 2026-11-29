package com.anistream.app.feature.websitehub.data

import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * Hands a confirmed `mailto:`/`tel:`/`sms:` link to Android.
 *
 * Only the small allowlist in [WebsiteSecurityPolicy] can reach this method, and
 * callers must ask the user first: a website cannot silently launch another app.
 */
fun Context.openConfirmedWebsiteLink(url: String): Boolean = runCatching {
    val decision = WebsiteSecurityPolicy.decide(url)
    if (decision !is WebsiteNavigation.External) return false
    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(decision.url)))
    true
}.getOrDefault(false)
