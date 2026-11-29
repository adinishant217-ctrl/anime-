package com.anistream.app.ui.screen.player

import com.anistream.app.FakeAnimeRepository
import com.anistream.app.FakeEpisodeMediaSourceRepository
import com.anistream.app.FakeLibraryRepository
import com.anistream.app.FakePlaybackEngine
import com.anistream.app.FakePlaybackProvider
import com.anistream.app.FakeSettingsRepository
import com.anistream.app.MainDispatcherRule
import com.anistream.app.TestData
import com.anistream.app.player.provider.PlaybackProviderRegistry
import com.anistream.app.player.source.PlaybackKind
import com.anistream.app.player.source.PlaybackResolver
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlayerViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private fun registryFor(episode: com.anistream.app.domain.model.EpisodeDetail): Pair<
        PlaybackProviderRegistry,
        FakePlaybackProvider
        > {
        val resolver = PlaybackResolver()
        val resolution = resolver.resolve(episode, preferredQuality = null, preferHighestQuality = true)
        val provider = FakePlaybackProvider(resolution = resolution)
        return PlaybackProviderRegistry(listOf(provider)) to provider
    }

    private fun viewModel(
        animeRepository: FakeAnimeRepository,
        library: FakeLibraryRepository,
        providers: PlaybackProviderRegistry,
        engine: FakePlaybackEngine,
        scope: kotlinx.coroutines.CoroutineScope
    ) = PlayerViewModel(
        animeSlug = "anime-a",
        initialEpisodeSlug = "anime-a-episode-1",
        animeRepository = animeRepository,
        libraryRepository = library,
        settingsRepository = FakeSettingsRepository(),
        mediaSourceRepository = FakeEpisodeMediaSourceRepository(),
        playbackProviders = providers,
        engine = engine,
        applicationScope = scope
    )

    @Test
    fun `embed-only episode opens the provider fallback and is still recorded`() =
        runTest(mainDispatcherRule.testDispatcher) {
            val animeRepository = FakeAnimeRepository()
            val library = FakeLibraryRepository()
            val engine = FakePlaybackEngine()
            val (providers, _) = registryFor(TestData.embedEpisode())

            val viewModel = viewModel(animeRepository, library, providers, engine, this)
            advanceUntilIdle()

            val state = viewModel.state.value
            assertFalse(state.sourceAvailable)
            assertEquals(PlaybackKind.EMBEDDED, state.playbackKind)
            assertEquals(3, state.embeddedSources.size)
            assertNotNull(state.selectedEmbeddedSource)
            assertNull(state.unavailableReason)
            assertNull(engine.preparedUrl)
            assertTrue(engine.stopped)
            assertNotNull(library.touchedEpisode)
            assertEquals(1, library.touchedEpisode?.second?.number)
        }

    @Test
    fun `direct source is prepared at the preferred quality`() =
        runTest(mainDispatcherRule.testDispatcher) {
            val engine = FakePlaybackEngine()
            val (providers, _) = registryFor(TestData.directEpisode())

            val viewModel = viewModel(
                FakeAnimeRepository(),
                FakeLibraryRepository(),
                providers,
                engine,
                this
            )
            advanceUntilIdle()

            val state = viewModel.state.value
            assertTrue(state.sourceAvailable)
            assertEquals("720p", state.selectedQuality)
            assertEquals("https://cdn.example.com/720.m3u8", engine.preparedUrl)
            assertEquals(0L, engine.preparedPosition)
            assertEquals("application/x-mpegURL", engine.preparedMimeType)
            assertTrue(engine.preparedHeaders["User-Agent"].orEmpty().isNotBlank())
        }

    @Test
    fun `direct playback names the provider that supplied the stream`() =
        runTest(mainDispatcherRule.testDispatcher) {
            val expected = PlaybackResolver()
                .resolve(TestData.directEpisode(), preferredQuality = null, preferHighestQuality = true)
                .sources
                .first()
                .providerName
            val (providers, _) = registryFor(TestData.directEpisode())

            val viewModel = viewModel(
                FakeAnimeRepository(),
                FakeLibraryRepository(),
                providers,
                FakePlaybackEngine(),
                this
            )
            advanceUntilIdle()

            assertEquals(expected, viewModel.state.value.sourceProviderName)
        }

    @Test
    fun `native playback error asks the provider once more`() =
        runTest(mainDispatcherRule.testDispatcher) {
            val engine = FakePlaybackEngine()
            val (providers, provider) = registryFor(TestData.directEpisode())
            val viewModel = viewModel(
                FakeAnimeRepository(),
                FakeLibraryRepository(),
                providers,
                engine,
                this
            )
            advanceUntilIdle()
            assertEquals(1, provider.resolveCount)

            engine.fail("The video source is offline or rejected the request.")
            advanceUntilIdle()

            assertEquals(2, provider.resolveCount)
            assertEquals(2, engine.prepareCount)
            assertEquals("https://cdn.example.com/720.m3u8", engine.preparedUrl)

            engine.fail("The video source is offline or rejected the request.")
            advanceUntilIdle()
            assertEquals(2, provider.resolveCount)
            assertEquals(
                "The video source is offline or rejected the request.",
                viewModel.state.value.playbackError
            )
        }

    @Test
    fun `metadata-only episode is reported as unavailable with official links`() =
        runTest(mainDispatcherRule.testDispatcher) {
            val animeRepository = FakeAnimeRepository()
            val viewModel = viewModel(
                animeRepository,
                FakeLibraryRepository(),
                PlaybackProviderRegistry(emptyList()),
                FakePlaybackEngine(),
                this
            )
            advanceUntilIdle()

            val state = viewModel.state.value
            assertFalse(state.sourceAvailable)
            assertEquals(PlaybackKind.UNAVAILABLE, state.playbackKind)
            assertNotNull(state.unavailableReason)
            assertEquals(TestData.detail().officialLinks, state.officialLinks)
            assertEquals("Anime A", state.animeTitle)
            assertNotNull(state.episode)
        }

    @Test
    fun `embedded provider errors are exposed for the fallback UI`() =
        runTest(mainDispatcherRule.testDispatcher) {
            val viewModel = viewModel(
                FakeAnimeRepository(),
                FakeLibraryRepository(),
                PlaybackProviderRegistry(emptyList()),
                FakePlaybackEngine(),
                this
            )
            advanceUntilIdle()

            viewModel.onEmbeddedPageError("The provider returned HTTP 403.")

            assertEquals("The provider returned HTTP 403.", viewModel.state.value.embeddedError)
            assertFalse(viewModel.state.value.embeddedLoading)
        }
}
