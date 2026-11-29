package com.anistream.app.feature.websitehub.ui

import android.content.Context
import android.graphics.Bitmap
import android.media.AudioManager
import android.net.http.SslError
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.anistream.app.feature.websitehub.components.WebsiteBottomToolbar
import com.anistream.app.feature.websitehub.components.WebsiteTopToolbar
import com.anistream.app.feature.websitehub.data.WebsiteNavigation
import com.anistream.app.feature.websitehub.data.WebsiteSecurityPolicy
import com.anistream.app.feature.websitehub.data.WebsiteWebViewConfig
import com.anistream.app.feature.websitehub.data.openConfirmedWebsiteLink
import com.anistream.app.feature.websitehub.model.WebsiteIdentity
import com.anistream.app.feature.websitehub.viewmodel.WebsiteBrowserViewModel
import com.anistream.app.ui.common.findActivity
import com.anistream.app.ui.common.openExternalUrl
import com.anistream.app.ui.theme.WarningAmber

private const val MAX_TITLE_LENGTH = 90

/**
 * A single-site browser: the page renders itself in a WebView, while AniStream
 * keeps its own toolbar, security policy, lifecycle handling and error states
 * around it.
 *
 * The WebView is the only component that ever talks to the website. AniStream
 * shares no credentials with it, adds no JavaScript bridge, and never accepts
 * an invalid certificate.
 */
@Suppress("DEPRECATION") // Audio focus for fullscreen video uses the API 24-25 signature.
@Composable
fun WebsiteBrowserScreen(
    initialUrl: String,
    viewModel: WebsiteBrowserViewModel,
    onExit: () -> Unit
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val isSaved by viewModel.isSaved.collectAsStateWithLifecycle()

    val pageUrl = rememberSaveable { mutableStateOf(initialUrl) }
    val pageTitle = rememberSaveable { mutableStateOf("") }
    val loading = rememberSaveable { mutableStateOf(true) }
    val progress = rememberSaveable { mutableStateOf(0) }
    val loadError = rememberSaveable { mutableStateOf<String?>(null) }
    val canGoBack = rememberSaveable { mutableStateOf(false) }
    val canGoForward = rememberSaveable { mutableStateOf(false) }
    val immersive = rememberSaveable { mutableStateOf(false) }

    val httpWarning = remember { mutableStateOf<String?>(null) }
    val blockedLink = remember { mutableStateOf<String?>(null) }
    val externalLink = remember { mutableStateOf<String?>(null) }
    val fullscreenView = remember { mutableStateOf<View?>(null) }
    val fullscreenCallback = remember { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }
    val webView = remember { mutableStateOf<WebView?>(null) }

    // The WebView writes its own back/forward history and scroll position here so
    // a rotation or a restored activity does not drop the user back to page one.
    val webViewState = rememberSaveable { Bundle() }

    fun exitFullscreen() {
        val callback = fullscreenCallback.value
        val view = fullscreenView.value
        fullscreenCallback.value = null
        fullscreenView.value = null
        (view?.parent as? ViewGroup)?.removeView(view)
        callback?.onCustomViewHidden()
    }

    fun reload() {
        loadError.value = null
        httpWarning.value = null
        webView.value?.reload()
    }

    BackHandler {
        when {
            fullscreenView.value != null -> exitFullscreen()
            immersive.value -> immersive.value = false
            webView.value?.canGoBack() == true -> webView.value?.goBack()
            else -> onExit()
        }
    }

    val chromeClient = remember {
        object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                progress.value = newProgress
                loading.value = newProgress < 100
            }

            override fun onReceivedTitle(view: WebView?, title: String?) {
                val label = title?.trim().orEmpty().take(MAX_TITLE_LENGTH)
                if (label.isNotEmpty() && label != "about:blank") {
                    pageTitle.value = label
                }
            }

            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                if (view == null || callback == null) return
                if (fullscreenView.value != null) {
                    // A second player asked for fullscreen while one is active.
                    callback.onCustomViewHidden()
                    return
                }
                fullscreenView.value = view
                fullscreenCallback.value = callback
            }

            override fun onHideCustomView() {
                exitFullscreen()
            }
        }
    }

    val webClient = remember {
        object : WebViewClient() {

            override fun shouldOverrideUrlLoading(
                view: WebView,
                request: WebResourceRequest
            ): Boolean {
                return when (val decision = WebsiteSecurityPolicy.decide(request.url.toString())) {
                    is WebsiteNavigation.InApp -> {
                        if (decision.url != request.url.toString()) {
                            view.loadUrl(decision.url)
                            true
                        } else {
                            false
                        }
                    }
                    is WebsiteNavigation.External -> {
                        externalLink.value = decision.url
                        true
                    }
                    is WebsiteNavigation.Blocked -> {
                        blockedLink.value = decision.message
                        true
                    }
                }
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                loading.value = true
                loadError.value = null
                httpWarning.value = null
                url?.let { pageUrl.value = it }
            }

            override fun onPageFinished(view: WebView, url: String?) {
                loading.value = false
                progress.value = 100
                canGoBack.value = view.canGoBack()
                canGoForward.value = view.canGoForward()
                url?.let { pageUrl.value = it }
            }

            override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                canGoBack.value = view.canGoBack()
                canGoForward.value = view.canGoForward()
                url?.let { visited ->
                    pageUrl.value = visited
                    viewModel.onPageChanged(visited)
                    val title = view.title?.takeIf { it.isNotBlank() } ?: pageTitle.value
                    viewModel.recordVisit(visited, title)
                }
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError
            ) {
                if (!request.isForMainFrame) return
                loading.value = false
                loadError.value = networkErrorMessage(error.errorCode)
            }

            override fun onReceivedHttpError(
                view: WebView,
                request: WebResourceRequest,
                errorResponse: WebResourceResponse
            ) {
                if (!request.isForMainFrame) return
                val status = errorResponse.statusCode
                if (status >= 400) {
                    httpWarning.value = "This website responded with HTTP $status."
                }
            }

            override fun onReceivedSslError(
                view: WebView,
                handler: SslErrorHandler,
                error: SslError
            ) {
                // Certificate errors are never bypassed, whatever the caller asks.
                handler.cancel()
                loading.value = false
                loadError.value = "AniStream blocked this page because the site's security " +
                    "certificate is not trusted."
            }
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> webView.value?.onResume()
                Lifecycle.Event.ON_PAUSE -> {
                    webView.value?.onPause()
                    webView.value?.let { view ->
                        webViewState.clear()
                        view.saveState(webViewState)
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    DisposableEffect(Unit) {
        onDispose {
            webView.value?.let { view ->
                view.stopLoading()
                (view.parent as? ViewGroup)?.removeView(view)
                view.destroy()
            }
            webView.value = null
        }
    }

    val chromeHidden = immersive.value || fullscreenView.value != null

    DisposableEffect(activity, chromeHidden) {
        val window = activity?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        if (chromeHidden) {
            controller?.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller?.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
        onDispose { controller?.show(WindowInsetsCompat.Type.systemBars()) }
    }

    // Fullscreen video keeps audio focus while it plays and releases it on exit,
    // so other apps do not talk over the video.
    val videoFullscreen = fullscreenView.value != null
    DisposableEffect(videoFullscreen) {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        if (videoFullscreen) {
            audioManager?.requestAudioFocus(
                null,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN
            )
        }
        onDispose { audioManager?.abandonAudioFocus(null) }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (!chromeHidden) {
                WebsiteTopToolbar(
                    title = pageTitle.value.ifBlank {
                        WebsiteIdentity.displayName(pageUrl.value)
                    },
                    url = pageUrl.value,
                    isSecure = pageUrl.value.startsWith("https://", ignoreCase = true),
                    isSaved = isSaved,
                    canGoBack = canGoBack.value,
                    onBack = {
                        if (canGoBack.value) webView.value?.goBack() else onExit()
                    },
                    onToggleSaved = {
                        viewModel.toggleSaved(pageUrl.value, pageTitle.value)
                    },
                    onRefresh = { reload() },
                    onOpenInBrowser = { context.openExternalUrl(pageUrl.value) },
                    onEnterImmersive = { immersive.value = true }
                )
                if (loading.value) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                AndroidView(
                    factory = { ctx ->
                        WebView(ctx).apply {
                            WebsiteWebViewConfig.applyTo(this)
                            webViewClient = webClient
                            webChromeClient = chromeClient
                            webView.value = this
                            if (webViewState.size() > 0) {
                                restoreState(webViewState)
                            } else {
                                loadUrl(initialUrl)
                            }
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )

                httpWarning.value?.let { message ->
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Filled.WarningAmber,
                                contentDescription = null,
                                tint = WarningAmber,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = message,
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = { httpWarning.value = null },
                                modifier = Modifier.size(30.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "Dismiss",
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }

                fullscreenView.value?.let { videoView ->
                    FullscreenVideoSurface(customView = videoView)
                }

                loadError.value?.let { message ->
                    BrowserErrorOverlay(
                        message = message,
                        onRetry = { reload() },
                        onOpenExternally = { context.openExternalUrl(pageUrl.value) }
                    )
                }
            }

            if (!chromeHidden) {
                WebsiteBottomToolbar(
                    canGoBack = canGoBack.value,
                    canGoForward = canGoForward.value,
                    onBack = { webView.value?.goBack() },
                    onForward = { webView.value?.goForward() },
                    onHome = onExit,
                    onRefresh = { reload() },
                    onEnterImmersive = { immersive.value = true }
                )
            }
        }

        if (immersive.value && fullscreenView.value == null) {
            SmallFloatingActionButton(
                onClick = { immersive.value = false },
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.FullscreenExit,
                    contentDescription = "Exit full-screen browsing"
                )
            }
        }
    }

    blockedLink.value?.let { message ->
        AlertDialog(
            onDismissRequest = { blockedLink.value = null },
            title = { Text("Link blocked") },
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = { blockedLink.value = null }) { Text("OK") }
            }
        )
    }

    externalLink.value?.let { link ->
        val scheme = link.substringBefore(':').lowercase()
        AlertDialog(
            onDismissRequest = { externalLink.value = null },
            title = { Text("Open in another app?") },
            text = {
                Text(
                    "This link uses the \"$scheme:\" scheme. AniStream can hand it to Android " +
                        "to open in a compatible app. Only continue if you trust this website."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        context.openConfirmedWebsiteLink(link)
                        externalLink.value = null
                    }
                ) {
                    Text("Open app")
                }
            },
            dismissButton = {
                TextButton(onClick = { externalLink.value = null }) { Text("Cancel") }
            }
        )
    }
}

/**
 * Hosts the WebView's fullscreen video surface. The player's own view is
 * re-parented here and detached again when fullscreen ends.
 */
@Composable
private fun FullscreenVideoSurface(customView: View) {
    AndroidView(
        factory = { ctx ->
            FrameLayout(ctx).apply {
                setBackgroundColor(android.graphics.Color.BLACK)
                (customView.parent as? ViewGroup)?.removeView(customView)
                addView(
                    customView,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                )
            }
        },
        modifier = Modifier.fillMaxSize()
    )
}

@Composable
private fun BrowserErrorOverlay(
    message: String,
    onRetry: () -> Unit,
    onOpenExternally: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 32.dp, vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Outlined.CloudOff,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(44.dp)
        )
        Spacer(Modifier.height(14.dp))
        Text(
            text = "This page didn't load",
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(18.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = onRetry) {
                Icon(
                    imageVector = Icons.Filled.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text("Try again")
            }
            OutlinedButton(onClick = onOpenExternally) {
                Text("Open in browser")
            }
        }
    }
}

private fun networkErrorMessage(errorCode: Int): String = when (errorCode) {
    WebViewClient.ERROR_HOST_LOOKUP ->
        "AniStream could not find this website. Check the address and your connection."
    WebViewClient.ERROR_CONNECT ->
        "AniStream could not connect to this website. It may be offline or refusing the request."
    WebViewClient.ERROR_TIMEOUT ->
        "The website took too long to respond."
    WebViewClient.ERROR_UNSUPPORTED_SCHEME ->
        "This website uses a protocol AniStream does not support."
    WebViewClient.ERROR_FAILED_SSL_HANDSHAKE ->
        "The secure connection to this website could not be established."
    WebViewClient.ERROR_BAD_URL ->
        "That address is not valid."
    WebViewClient.ERROR_TOO_MANY_REQUESTS ->
        "The website is rate-limiting requests. Try again in a moment."
    else -> "AniStream could not load this page."
}
