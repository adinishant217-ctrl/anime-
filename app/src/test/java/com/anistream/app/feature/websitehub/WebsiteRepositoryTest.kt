package com.anistream.app.feature.websitehub

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.test.core.app.ApplicationProvider
import com.anistream.app.feature.websitehub.data.DataStoreWebsiteRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class WebsiteRepositoryTest {

    private lateinit var scope: CoroutineScope
    private lateinit var store: DataStore<Preferences>
    private lateinit var file: File
    private lateinit var repository: DataStoreWebsiteRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        file = File(context.cacheDir, "website-hub-${System.nanoTime()}.preferences_pb")
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        store = PreferenceDataStoreFactory.create(scope = scope, produceFile = { file })
        repository = DataStoreWebsiteRepository(store)
    }

    @After
    fun tearDown() {
        scope.cancel()
        file.delete()
    }

    @Test
    fun `saving a bare address stores a canonical https entry`() = runTest {
        repository.saveWebsite("example.com", null)

        val saved = repository.savedWebsites.first()
        assertEquals(1, saved.size)
        assertEquals("https://example.com/", saved[0].url)
        assertEquals("Example", saved[0].name)
        assertEquals("https://example.com/favicon.ico", saved[0].faviconUrl)
    }

    @Test
    fun `saving the same site twice updates it instead of duplicating`() = runTest {
        repository.saveWebsite("https://example.com/", null)
        repository.saveWebsite("https://EXAMPLE.com", "Example Two")

        val saved = repository.savedWebsites.first()
        assertEquals(1, saved.size)
        assertEquals("Example Two", saved[0].name)
        assertEquals("https://example.com/", saved[0].url)
    }

    @Test
    fun `removing a saved site leaves the rest untouched`() = runTest {
        repository.saveWebsite("example.com", null)
        repository.saveWebsite("anime.example.org", null)

        repository.removeWebsite("https://example.com/")

        val saved = repository.savedWebsites.first()
        assertEquals(listOf("https://anime.example.org/"), saved.map { it.url })
    }

    @Test
    fun `invalid addresses are never persisted`() = runTest {
        repository.saveWebsite("javascript:alert(1)", "bad")
        repository.saveWebsite("https://user:secret@example.com", "bad")
        repository.recordVisit("file:///sdcard/secret.txt", "bad")

        assertTrue(repository.savedWebsites.first().isEmpty())
        assertTrue(repository.recentlyVisited.first().isEmpty())
    }

    @Test
    fun `recent visits are newest first and deduplicated`() = runTest {
        repository.recordVisit("https://example.com", "Example")
        repository.recordVisit("https://anime.example.org", "Anime")
        repository.recordVisit("https://example.com", "Example reloaded")

        val recent = repository.recentlyVisited.first()
        assertEquals(2, recent.size)
        assertEquals("https://example.com/", recent[0].url)
        assertEquals("Example reloaded", recent[0].name)
    }

    @Test
    fun `recent visits are capped`() = runTest {
        repeat(25) { index ->
            repository.recordVisit("https://site$index.example", "Site $index")
        }

        val recent = repository.recentlyVisited.first()
        assertEquals(20, recent.size)
        assertEquals("https://site24.example/", recent.first().url)
    }

    @Test
    fun `clearing recent visits keeps saved websites`() = runTest {
        repository.saveWebsite("example.com", null)
        repository.recordVisit("https://example.com", "Example")

        repository.clearRecentVisits()

        assertTrue(repository.recentlyVisited.first().isEmpty())
        assertEquals(1, repository.savedWebsites.first().size)
    }

    @Test
    fun `clearing browsing data removes saved sites and history`() = runTest {
        repository.saveWebsite("example.com", null)
        repository.recordVisit("https://example.com", "Example")

        repository.clearBrowsingData()

        assertTrue(repository.savedWebsites.first().isEmpty())
        assertTrue(repository.recentlyVisited.first().isEmpty())
    }

    @Test
    fun `a saved site is not listed as recently visited`() = runTest {
        repository.saveWebsite("example.com", null)

        val saved = repository.savedWebsites.first()
        val recent = repository.recentlyVisited.first()
        assertEquals(1, saved.size)
        assertTrue(recent.isEmpty())
        assertFalse(saved.single().url.startsWith("http://"))
    }
}
