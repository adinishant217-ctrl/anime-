package com.anistream.app.feature.websitehub.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.anistream.app.feature.websitehub.data.WebsiteRepository
import com.anistream.app.feature.websitehub.model.WebsiteIdentity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Keeps the browser's bookmark state and recent-visit history in sync with the
 * repository while the WebView owns navigation itself.
 */
class WebsiteBrowserViewModel(
    private val repository: WebsiteRepository
) : ViewModel() {

    private val currentUrl = MutableStateFlow("")

    val isSaved: StateFlow<Boolean> = combine(currentUrl, repository.savedWebsites) { url, saved ->
        url.isNotBlank() && saved.any { it.url == url }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    fun onPageChanged(url: String) {
        currentUrl.value = url
    }

    /** Records a visited page for the hub's history. */
    fun recordVisit(url: String, title: String?) {
        val label = title?.trim()?.takeIf { it.isNotBlank() }
            ?: WebsiteIdentity.displayName(url)
        viewModelScope.launch {
            repository.recordVisit(url, label, WebsiteIdentity.faviconUrl(url))
        }
    }

    fun toggleSaved(url: String, title: String?) {
        if (url.isBlank()) return
        val label = title?.trim()?.takeIf { it.isNotBlank() }
            ?: WebsiteIdentity.displayName(url)
        viewModelScope.launch {
            if (isSaved.value) {
                repository.removeWebsite(url)
            } else {
                repository.saveWebsite(url, label, WebsiteIdentity.faviconUrl(url))
            }
        }
    }
}
