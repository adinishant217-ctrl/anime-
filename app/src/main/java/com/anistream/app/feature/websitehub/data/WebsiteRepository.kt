package com.anistream.app.feature.websitehub.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.anistream.app.feature.websitehub.model.RecentWebsite
import com.anistream.app.feature.websitehub.model.SavedWebsite
import com.anistream.app.feature.websitehub.model.WebsiteIdentity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Local store for the hub's saved sites and recent visits.
 *
 * Only addresses, display labels and the origin favicon URL are persisted.
 * Page content, passwords, form data and session tokens are never read or
 * written here.
 */
interface WebsiteRepository {
    val savedWebsites: Flow<List<SavedWebsite>>
    val recentlyVisited: Flow<List<RecentWebsite>>

    suspend fun saveWebsite(url: String, name: String?, faviconUrl: String? = null)
    suspend fun removeWebsite(url: String)
    suspend fun recordVisit(url: String, name: String?, faviconUrl: String? = null)
    suspend fun clearRecentVisits()
    suspend fun clearBrowsingData()
}

private val Context.websiteHubDataStore: DataStore<Preferences> by
    preferencesDataStore(name = "anistream_website_hub")

class DataStoreWebsiteRepository(
    private val store: DataStore<Preferences>
) : WebsiteRepository {

    constructor(context: Context) : this(context.applicationContext.websiteHubDataStore)

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    override val savedWebsites: Flow<List<SavedWebsite>> = store.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> decode<SavedWebsite>(preferences[Keys.SAVED_WEBSITES]) }
        .map { sites -> sites.sortedByDescending { it.savedAt } }

    override val recentlyVisited: Flow<List<RecentWebsite>> = store.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> decode<RecentWebsite>(preferences[Keys.RECENT_WEBSITES]) }
        .map { visits -> visits.sortedByDescending { it.visitedAt } }

    override suspend fun saveWebsite(url: String, name: String?, faviconUrl: String?) {
        val address = WebsiteUrls.parse(url) as? WebsiteAddress.Valid ?: return
        val now = System.currentTimeMillis()
        store.edit { preferences ->
            val current = decode<SavedWebsite>(preferences[Keys.SAVED_WEBSITES])
            val existing = current.firstOrNull { it.url == address.url }
            val label = name?.takeIf { it.isNotBlank() } ?: existing?.name
                ?: WebsiteIdentity.displayName(address.url)
            val updated = SavedWebsite(
                url = address.url,
                name = label.take(MAX_NAME_LENGTH),
                faviconUrl = faviconUrl ?: WebsiteIdentity.faviconUrl(address.url),
                savedAt = existing?.savedAt ?: now
            )
            val merged = (listOf(updated) + current.filterNot { it.url == address.url })
                .take(MAX_SAVED_WEBSITES)
            preferences[Keys.SAVED_WEBSITES] = json.encodeToString(merged)
        }
    }

    override suspend fun removeWebsite(url: String) {
        val address = WebsiteUrls.parse(url) as? WebsiteAddress.Valid ?: return
        store.edit { preferences ->
            val current = decode<SavedWebsite>(preferences[Keys.SAVED_WEBSITES])
            preferences[Keys.SAVED_WEBSITES] =
                json.encodeToString(current.filterNot { it.url == address.url })
        }
    }

    override suspend fun recordVisit(url: String, name: String?, faviconUrl: String?) {
        val address = WebsiteUrls.parse(url) as? WebsiteAddress.Valid ?: return
        val now = System.currentTimeMillis()
        store.edit { preferences ->
            val current = decode<RecentWebsite>(preferences[Keys.RECENT_WEBSITES])
            val savedName = decode<SavedWebsite>(preferences[Keys.SAVED_WEBSITES])
                .firstOrNull { it.url == address.url }?.name
            val label = name?.takeIf { it.isNotBlank() } ?: savedName
                ?: WebsiteIdentity.displayName(address.url)
            val visit = RecentWebsite(
                url = address.url,
                name = label.take(MAX_NAME_LENGTH),
                faviconUrl = faviconUrl ?: WebsiteIdentity.faviconUrl(address.url),
                visitedAt = now
            )
            val merged = (listOf(visit) + current.filterNot { it.url == address.url })
                .take(MAX_RECENT_WEBSITES)
            preferences[Keys.RECENT_WEBSITES] = json.encodeToString(merged)
        }
    }

    override suspend fun clearRecentVisits() {
        store.edit { preferences -> preferences.remove(Keys.RECENT_WEBSITES) }
    }

    override suspend fun clearBrowsingData() {
        store.edit { preferences ->
            preferences.remove(Keys.SAVED_WEBSITES)
            preferences.remove(Keys.RECENT_WEBSITES)
        }
    }

    private inline fun <reified T> decode(raw: String?): List<T> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<T>>(raw) }.getOrDefault(emptyList())
    }

    private object Keys {
        val SAVED_WEBSITES = stringPreferencesKey("saved_websites")
        val RECENT_WEBSITES = stringPreferencesKey("recent_websites")
    }

    private companion object {
        const val MAX_SAVED_WEBSITES = 60
        const val MAX_RECENT_WEBSITES = 20
        const val MAX_NAME_LENGTH = 80
    }
}
