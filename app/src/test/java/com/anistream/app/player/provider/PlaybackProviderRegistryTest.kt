package com.anistream.app.player.provider

import com.anistream.app.FakePlaybackProvider
import com.anistream.app.domain.model.OfficialLink
import com.anistream.app.player.source.DirectPlaybackSource
import com.anistream.app.player.source.PlaybackKind
import com.anistream.app.player.source.PlaybackResolution
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackProviderRegistryTest {

    private val request = PlaybackRequest(
        animeId = "1",
        animeTitle = "Cowboy Bebop",
        episodeNumber = 1,
        episodeTitle = "Asteroid Blues"
    )

    private fun native(providerName: String = "Authorized media source") = PlaybackResolution(
        kind = PlaybackKind.NATIVE,
        sources = listOf(
            DirectPlaybackSource(
                url = "https://media.example.test/video/1.m3u8",
                qualityLabel = "1080p",
                providerName = providerName,
                mimeType = "application/x-mpegURL"
            )
        ),
        embeddedSources = emptyList(),
        providers = emptyList(),
        headers = emptyMap()
    )

    @Test
    fun `no configured provider yields an explicit unavailable result`() = runTest {
        val resolution = PlaybackProviderRegistry(emptyList())
            .resolve(request, preferredQuality = null, preferHighestQuality = true)

        assertEquals(PlaybackKind.UNAVAILABLE, resolution.kind)
        assertTrue(resolution.sources.isEmpty())
        assertTrue(resolution.unavailableReason!!.contains("No authorized playback provider"))
    }

    @Test
    fun `official links are offered in the fallback message`() = runTest {
        val withLinks = request.copy(
            officialLinks = listOf(OfficialLink("Crunchyroll", "https://www.crunchyroll.com/"))
        )

        val resolution = PlaybackProviderRegistry(emptyList())
            .resolve(withLinks, preferredQuality = null, preferHighestQuality = true)

        assertTrue(resolution.unavailableReason!!.contains("official provider links"))
    }

    @Test
    fun `the first provider that has a playable source wins`() = runTest {
        val empty = FakePlaybackProvider(resolution = null)
        val playable = FakePlaybackProvider(resolution = native())
        val later = FakePlaybackProvider(resolution = native("Later provider"))

        val resolution = PlaybackProviderRegistry(listOf(empty, playable, later))
            .resolve(request, preferredQuality = null, preferHighestQuality = true)

        assertEquals(PlaybackKind.NATIVE, resolution.kind)
        assertEquals("Authorized media source", resolution.sources.single().providerName)
        assertEquals(0, later.resolveCount)
    }

    @Test
    fun `a provider that throws is skipped without crashing playback`() = runTest {
        val broken = object : PlaybackProvider {
            override val id = "broken"
            override val displayName = "Broken"
            override suspend fun resolve(request: PlaybackRequest): PlaybackResolution? =
                throw IllegalStateException("boom")
        }
        val working = FakePlaybackProvider(resolution = native())

        val resolution = PlaybackProviderRegistry(listOf(broken, working))
            .resolve(request, preferredQuality = null, preferHighestQuality = true)

        assertEquals(PlaybackKind.NATIVE, resolution.kind)
    }

    @Test
    fun `an unplayable resolution is treated as no source`() = runTest {
        val unsupported = FakePlaybackProvider(
            resolution = PlaybackResolution(
                kind = PlaybackKind.UNAVAILABLE,
                sources = emptyList(),
                embeddedSources = emptyList(),
                providers = emptyList(),
                headers = emptyMap()
            )
        )

        val resolution = PlaybackProviderRegistry(listOf(unsupported))
            .resolve(request, preferredQuality = null, preferHighestQuality = true)

        assertEquals(PlaybackKind.UNAVAILABLE, resolution.kind)
        // The unplayable resolution is inspected but not presented as playback.
        assertEquals(1, unsupported.resolveCount)
    }

    @Test
    fun `a configured provider's own explanation is kept in the fallback`() = runTest {
        val reason = "No authorized media source is saved for this episode."
        val configured = FakePlaybackProvider(
            resolution = PlaybackResolution(
                kind = PlaybackKind.UNAVAILABLE,
                sources = emptyList(),
                embeddedSources = emptyList(),
                providers = emptyList(),
                headers = emptyMap(),
                unavailableReason = reason
            )
        )

        val resolution = PlaybackProviderRegistry(listOf(configured))
            .resolve(request, preferredQuality = null, preferHighestQuality = true)

        assertTrue(resolution.unavailableReason!!.startsWith(reason))
        assertTrue(resolution.unavailableReason!!.contains("No authorized playback provider"))
    }

    @Test
    fun `provider quality preference never adds sources`() = runTest {
        val provider = FakePlaybackProvider(resolution = native())
        val resolution = PlaybackProviderRegistry(listOf(provider))
            .resolve(request, preferredQuality = "4K", preferHighestQuality = true)

        assertEquals(1, resolution.sources.size)
        assertEquals("1080p", resolution.sources.single().qualityLabel)
        assertFalse(resolution.embeddedSources.isNotEmpty())
        assertNull(resolution.unavailableReason)
    }
}
