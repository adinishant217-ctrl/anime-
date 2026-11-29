package com.anistream.app.feature.websitehub.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.anistream.app.feature.websitehub.data.WebsiteAddress
import com.anistream.app.feature.websitehub.data.WebsiteRepository
import com.anistream.app.feature.websitehub.data.WebsiteUrls
import com.anistream.app.feature.websitehub.model.RecentWebsite
import com.anistream.app.feature.websitehub.model.SavedWebsite
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class WebsiteHubUiState(
    val urlInput: String = "",
    val inputError: String? = null,
    val savedWebsites: List<SavedWebsite> = emptyList(),
    val recentlyVisited: List<RecentWebsite> = emptyList(),
    /** Set once when a validated address should be opened, then consumed. */
    val openRequest: String? = null,
    val message: String? = null
) {
    val isEmpty: Boolean
        get() = savedWebsites.isEmpty() && recentlyVisited.isEmpty()

    fun isSaved(url: String): Boolean = savedWebsites.any { it.url == url }
}

class WebsiteHubViewModel(
    private val repository: WebsiteRepository
) : ViewModel() {

    private val uiState = MutableStateFlow(WebsiteHubUiState())
    val state: StateFlow<WebsiteHubUiState> = uiState.asStateFlow()

    init {
        viewModelScope.launch {
            repository.savedWebsites.collect { saved ->
                uiState.update { it.copy(savedWebsites = saved) }
            }
        }
        viewModelScope.launch {
            repository.recentlyVisited.collect { recent ->
                uiState.update { it.copy(recentlyVisited = recent) }
            }
        }
    }

    fun onUrlChange(value: String) {
        uiState.update { it.copy(urlInput = value, inputError = null) }
    }

    /** Validates the typed address and asks the browser to open it. */
    fun openInput() {
        when (val address = WebsiteUrls.parse(uiState.value.urlInput)) {
            is WebsiteAddress.Valid ->
                uiState.update { it.copy(inputError = null, openRequest = address.url) }
            is WebsiteAddress.Invalid ->
                uiState.update { it.copy(inputError = address.reason) }
        }
    }

    fun open(url: String) {
        uiState.update { it.copy(openRequest = url, inputError = null) }
    }

    fun consumeOpenRequest() {
        uiState.update { it.copy(openRequest = null) }
    }

    /** Saves the typed address without opening it. */
    fun saveInput() {
        when (val address = WebsiteUrls.parse(uiState.value.urlInput)) {
            is WebsiteAddress.Valid -> {
                uiState.update {
                    it.copy(urlInput = "", inputError = null, message = "Saved ${address.host}")
                }
                viewModelScope.launch {
                    repository.saveWebsite(address.url, null)
                }
            }
            is WebsiteAddress.Invalid ->
                uiState.update { it.copy(inputError = address.reason) }
        }
    }

    fun saveRecent(recent: RecentWebsite) {
        viewModelScope.launch {
            repository.saveWebsite(recent.url, recent.name, recent.faviconUrl)
        }
    }

    fun removeWebsite(url: String) {
        viewModelScope.launch { repository.removeWebsite(url) }
    }

    fun toggleSaved(url: String) {
        viewModelScope.launch {
            if (uiState.value.isSaved(url)) {
                repository.removeWebsite(url)
            } else {
                repository.saveWebsite(url, null)
            }
        }
    }

    fun clearRecentVisits() {
        viewModelScope.launch { repository.clearRecentVisits() }
    }

    /** Clears saved sites and recent visits; WebView data is cleared by the UI layer. */
    fun clearBrowsingData() {
        viewModelScope.launch { repository.clearBrowsingData() }
    }

    fun consumeMessage() {
        uiState.update { it.copy(message = null) }
    }
}
