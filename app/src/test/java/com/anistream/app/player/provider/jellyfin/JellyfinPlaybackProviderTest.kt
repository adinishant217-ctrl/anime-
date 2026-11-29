package com.anistream.app.player.provider.jellyfin

import androidx.media3.common.MimeTypes
import com.anistream.app.player.provider.PlaybackRequest
import com.anistream.app.player.source.PlaybackKind
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class JellyfinPlaybackProviderTest {

    private val config = JellyfinConfig("http://192.168.1.10:8096/", "secret-key")

    private fun request(episode: Int = 2) = PlaybackRequest(
        animeId = "1",
        animeTitle = "Cowboy Bebop",
        episodeNumber = episode,
        episodeTitle = "Asteroid Blues"
    )

    private fun episode(
        id: String = "ep-2",
        index: Int? = 2,
        container: String? = "mkv",
        height: Int? = 1080,
        supportsDirectPlay: Boolean = true
    ) = JellyfinEpisode(
        id = id,
        name = "Asteroid Blues",
        indexNumber = index,
        seasonNumber = 1,
        mediaSourceId = "source-$id",
        container = container,
        height = height,
        supportsDirectPlay = supportsDirectPlay
    )

    private fun provider(
        api: JellyfinApi,
        configProvider: suspend () -> JellyfinConfig? = { config }
    ) = JellyfinPlaybackProvider(api = api, configProvider = configProvider)

    @Test
    fun `without a configured server the provider declines instead of inventing a stream`() =
        runTest {
            val api = FakeJellyfinApi(series = listOf(JellyfinItem("s1", "Cowboy Bebop", false)))
            val resolution = provider(api) { null }.resolve(request())

            assertNull(resolution)
        }

    @Test
    fun `direct-play container streams the original file from the library`() = runTest {
        val api = FakeJellyfinApi(
            series = listOf(JellyfinItem("s1", "Cowboy Bebop", false)),
            episodes = listOf(episode())
        )

        val resolution = provider(api).resolve(request())

        requireNotNull(resolution)
        assertEquals(PlaybackKind.NATIVE, resolution.kind)
        val source = resolution.sources.single()
        assertEquals(
            "http://192.168.1.10:8096/Videos/ep-2/stream?static=true&MediaSourceId=source-ep-2",
            source.url
        )
        assertEquals("1080p (direct)", source.qualityLabel)
        assertEquals(MimeTypes.VIDEO_MATROSKA, source.mimeType)
        assertEquals("Jellyfin library", source.providerName)
        assertTrue(source.headers.getValue("Authorization").contains("Token=\"secret-key\""))
    }

    @Test
    fun `matroska is direct playable but an unknown container uses the hls endpoint`() = runTest {
        val api = FakeJellyfinApi(
            series = listOf(JellyfinItem("s1", "Cowboy Bebop", false)),
            episodes = listOf(episode(container = "avi"))
        )

        val source = provider(api).resolve(request())!!.sources.single()

        assertTrue(source.url.contains("/master.m3u8?"))
        assertEquals(MimeTypes.APPLICATION_M3U8, source.mimeType)
        assertEquals("1080p (HLS)", source.qualityLabel)
    }

    @Test
    fun `a file the server refuses to direct play uses hls`() = runTest {
        val api = FakeJellyfinApi(
            series = listOf(JellyfinItem("s1", "Cowboy Bebop", false)),
            episodes = listOf(episode(container = "mp4", supportsDirectPlay = false))
        )

        val source = provider(api).resolve(request())!!.sources.single()

        assertTrue(source.url.contains("/master.m3u8?"))
    }

    @Test
    fun `missing episode reports the gap in the user's library`() = runTest {
        val api = FakeJellyfinApi(
            series = listOf(JellyfinItem("s1", "Cowboy Bebop", false)),
            episodes = listOf(episode(index = 1))
        )

        val resolution = provider(api).resolve(request(episode = 9))!!

        assertEquals(PlaybackKind.UNAVAILABLE, resolution.kind)
        assertTrue(resolution.unavailableReason!!.contains("no file for episode 9"))
        assertTrue(resolution.sources.isEmpty())
    }

    @Test
    fun `a title missing from the library reports that honestly`() = runTest {
        val api = FakeJellyfinApi(series = listOf(JellyfinItem("x", "SpongeBob", false)))

        val resolution = provider(api).resolve(request())!!

        assertEquals(PlaybackKind.UNAVAILABLE, resolution.kind)
        assertTrue(resolution.unavailableReason!!.contains("not in your Jellyfin library"))
    }

    @Test
    fun `network failure is an unavailable result with an actionable reason`() = runTest {
        val api = FakeJellyfinApi(error = IOException("offline"))

        val resolution = provider(api).resolve(request())!!

        assertEquals(PlaybackKind.UNAVAILABLE, resolution.kind)
        assertTrue(resolution.unavailableReason!!.contains("Cannot reach the configured Jellyfin server"))
    }

    @Test
    fun `rejected api key is reported as an auth failure`() = runTest {
        val api = FakeJellyfinApi(error = JellyfinAuthException())

        val resolution = provider(api).resolve(request())!!

        assertTrue(resolution.unavailableReason!!.contains("rejected the API key"))
    }

    @Test
    fun `a movie item streams directly when the catalogue entry is a film`() = runTest {
        val api = FakeJellyfinApi(
            series = listOf(JellyfinItem("m1", "Cowboy Bebop: The Movie", true)),
            movie = episode(id = "movie-file", index = null, container = "mp4")
        )

        val resolution = provider(api).resolve(request(episode = 1))!!

        assertEquals(PlaybackKind.NATIVE, resolution.kind)
        assertTrue(resolution.sources.single().url.contains("/Videos/movie-file/stream?static=true"))
    }

    @Test
    fun `an invalid configured address never reaches the network`() = runTest {
        val api = FakeJellyfinApi(series = listOf(JellyfinItem("s1", "Cowboy Bebop", false)))
        val badConfig = JellyfinConfig.from("not a url", "key")

        val resolution = provider(api) { badConfig }.resolve(request())!!

        assertEquals(PlaybackKind.UNAVAILABLE, resolution.kind)
        assertTrue(resolution.unavailableReason!!.contains("not a valid http(s) URL"))
        assertEquals(0, api.searchCalls)
    }

    @Test
    fun `resolution carries the provider for the ui and no fabricated embedded sources`() =
        runTest {
            val api = FakeJellyfinApi(
                series = listOf(JellyfinItem("s1", "Cowboy Bebop", false)),
                episodes = listOf(episode())
            )

            val resolution = provider(api).resolve(request())!!

            assertEquals("Jellyfin library", resolution.providers.single().name)
            assertTrue(resolution.embeddedSources.isEmpty())
            assertNull(resolution.unavailableReason)
            assertFalse(resolution.sources.isEmpty())
            assertNotNull(resolution.sources.single().headers["User-Agent"])
        }

    private class FakeJellyfinApi(
        var series: List<JellyfinItem> = emptyList(),
        var episodes: List<JellyfinEpisode> = emptyList(),
        var movie: JellyfinEpisode? = null,
        var error: Exception? = null
    ) : JellyfinApi {
        var searchCalls: Int = 0

        override suspend fun searchLibrary(
            config: JellyfinConfig,
            query: String
        ): List<JellyfinItem> {
            searchCalls++
            error?.let { throw it }
            return series
        }

        override suspend fun listEpisodes(
            config: JellyfinConfig,
            seriesId: String
        ): List<JellyfinEpisode> {
            error?.let { throw it }
            return episodes
        }

        override suspend fun getMovie(
            config: JellyfinConfig,
            itemId: String
        ): JellyfinEpisode? {
            error?.let { throw it }
            return movie
        }
    }
}
