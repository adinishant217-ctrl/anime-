package com.anistream.app.data.remote.jikan

import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response

class JikanAnimeRemoteDataSourceTest {

    private val json = "application/json".toMediaType()

    private fun fixture(name: String): String =
        checkNotNull(javaClass.classLoader?.getResourceAsStream("fixtures/$name")) {
            "Missing fixture $name"
        }.bufferedReader().use { it.readText() }

    private fun ok(name: String): Response<ResponseBody> =
        Response.success(fixture(name).toResponseBody(json))

    private fun rateLimited(): Response<ResponseBody> =
        Response.error(429, "{\"message\":\"too many requests\"}".toResponseBody(json))

    private class FakeJikanApi(
        private val respond: (call: String) -> Response<ResponseBody>
    ) : JikanApi {
        val calls = mutableListOf<String>()

        override suspend fun anime(
            query: String?, page: Int, limit: Int, type: String?,
            status: String?, genres: String?, orderBy: String?, sort: String?, sfw: Boolean?
        ): Response<ResponseBody> {
            calls += "anime?q=$query&page=$page&genres=$genres&status=$status&order_by=$orderBy&sort=$sort&limit=$limit"
            return respond("anime")
        }

        override suspend fun topAnime(
            page: Int, limit: Int, filter: String?, sfw: Boolean?
        ): Response<ResponseBody> {
            calls += "top/anime?page=$page&limit=$limit"
            return respond("top/anime")
        }

        override suspend fun seasonNow(page: Int, limit: Int, sfw: Boolean?): Response<ResponseBody> {
            calls += "seasons/now?page=$page&limit=$limit"
            return respond("seasons/now")
        }

        override suspend fun seasonUpcoming(
            page: Int, limit: Int, sfw: Boolean?
        ): Response<ResponseBody> {
            calls += "seasons/upcoming?page=$page&limit=$limit"
            return respond("seasons/upcoming")
        }

        override suspend fun schedules(page: Int, limit: Int, sfw: Boolean?): Response<ResponseBody> {
            calls += "schedules?page=$page&limit=$limit"
            return respond("schedules")
        }

        override suspend fun animeGenres(): Response<ResponseBody> {
            calls += "genres/anime"
            return respond("genres")
        }

        override suspend fun animeFull(id: Int): Response<ResponseBody> {
            calls += "anime/$id/full"
            return respond("anime/$id/full")
        }

        override suspend fun animeEpisodes(id: Int, page: Int): Response<ResponseBody> {
            calls += "anime/$id/episodes?page=$page"
            return respond("anime/$id/episodes")
        }

        fun count(prefix: String): Int = calls.count { it.startsWith(prefix) }
    }

    @Test
    fun `season listings map into paged catalogue entries`() = runTest {
        val api = FakeJikanApi { ok("season_now.json") }
        val source = JikanAnimeRemoteDataSource(api, pause = { })

        val page = source.fetchOngoing(1).getOrThrow()

        assertTrue(page.items.isNotEmpty())
        assertTrue(page.items.all { it.coverUrl?.startsWith("https://") == true })
        assertTrue(page.items.all { it.title.isNotBlank() && it.slug.toInt() > 0 })
        assertTrue(api.calls.single().startsWith("seasons/now?page=1"))
        assertTrue(api.calls.single().endsWith("limit=25"))
    }

    @Test
    fun `popular and upcoming use their own endpoints`() = runTest {
        val api = FakeJikanApi { call ->
            if (call == "top/anime") ok("top_anime.json") else ok("season_upcoming.json")
        }
        val source = JikanAnimeRemoteDataSource(api, pause = { })

        val popular = source.fetchPopular(2).getOrThrow()
        val upcoming = source.fetchUpcoming(1).getOrThrow()

        assertTrue(popular.items.isNotEmpty())
        assertTrue(upcoming.items.isNotEmpty())
        assertEquals(1, api.count("top/anime?page=2"))
        assertEquals(1, api.count("seasons/upcoming?page=1"))
    }

    @Test
    fun `genre browse sends the numeric mal id`() = runTest {
        val api = FakeJikanApi { ok("season_now.json") }
        val source = JikanAnimeRemoteDataSource(api, pause = { })

        source.fetchGenreAnime("1", 3).getOrThrow()

        val call = api.calls.single()
        assertTrue(call.contains("genres=1"))
        assertTrue(call.contains("page=3"))
        assertTrue(call.contains("order_by=popularity"))
    }

    @Test
    fun `search keeps the query and total from pagination`() = runTest {
        val api = FakeJikanApi { ok("search_old_anime.json") }
        val source = JikanAnimeRemoteDataSource(api, pause = { })

        val result = source.search("  cowboy bebop  ").getOrThrow()

        assertEquals("  cowboy bebop  ", result.query)
        assertTrue(result.total >= result.items.size)
        assertTrue(result.items.isNotEmpty())
        assertTrue(api.calls.single().contains("q=cowboy bebop"))
        assertTrue(api.calls.single().contains("order_by=members"))
    }

    @Test
    fun `detail loads the full record and every episode page`() = runTest {
        val api = FakeJikanApi { call ->
            when {
                call.endsWith("/full") -> ok("anime_full.json")
                call.contains("/episodes") -> ok("anime_episodes.json")
                else -> error("unexpected call $call")
            }
        }
        val source = JikanAnimeRemoteDataSource(api, pause = { })

        val detail = source.fetchAnimeDetail("1").getOrThrow()

        assertEquals("1", detail.slug)
        assertEquals(26, detail.episodes.size)
        assertTrue(detail.episodesComplete)
        assertEquals("1-ep-1", detail.episodes.first().slug)
        assertTrue(detail.officialLinks.isNotEmpty())
        assertNotNull(detail.bannerUrl)
        assertEquals(1, api.count("anime/1/full"))
        assertEquals(1, api.count("anime/1/episodes?page=1"))
    }

    @Test
    fun `episode slugs also resolve their title`() = runTest {
        val api = FakeJikanApi { call ->
            when {
                call.endsWith("/full") -> ok("anime_full.json")
                call.contains("/episodes") -> ok("anime_episodes.json")
                else -> error("unexpected call $call")
            }
        }
        val source = JikanAnimeRemoteDataSource(api, pause = { })

        val episode = source.fetchEpisode("1-ep-2").getOrThrow()

        assertEquals("1-ep-2", episode.slug)
        assertEquals("1-ep-3", episode.nextEpisodeSlug)
        assertEquals("1-ep-1", episode.previousEpisodeSlug)
        assertTrue(episode.qualities.isEmpty())
    }

    @Test
    fun `a cached response is served without another request`() = runTest {
        var now = 1_000L
        val api = FakeJikanApi { ok("season_now.json") }
        val source = JikanAnimeRemoteDataSource(api, clock = { now }, pause = { })

        source.fetchOngoing(1).getOrThrow()
        source.fetchOngoing(1).getOrThrow()

        assertEquals(1, api.count("seasons/now?page=1"))

        now += 6 * 60 * 1000L
        source.fetchOngoing(1).getOrThrow()

        assertEquals(2, api.count("seasons/now?page=1"))
    }

    @Test
    fun `a rate limited response is retried once`() = runTest {
        var attempts = 0
        val waits = mutableListOf<Long>()
        val api = FakeJikanApi {
            attempts++
            if (attempts == 1) rateLimited() else ok("season_now.json")
        }
        val source = JikanAnimeRemoteDataSource(api, pause = { waits += it })

        val page = source.fetchOngoing(1).getOrThrow()

        assertTrue(page.items.isNotEmpty())
        assertEquals(2, attempts)
        assertTrue("expected a Retry-After backoff, got $waits", waits.any { it in 500L..5_000L })
    }

    @Test
    fun `repeated rate limiting surfaces an error instead of looping`() = runTest {
        val api = FakeJikanApi { rateLimited() }
        val source = JikanAnimeRemoteDataSource(api, pause = { })

        val result = source.fetchOngoing(1)

        assertTrue(result.isFailure)
        assertEquals(2, api.count("seasons/now?page=1"))
    }

    @Test
    fun `an invalid slug fails without touching the network`() = runTest {
        val api = FakeJikanApi { error("network must not be used") }
        val source = JikanAnimeRemoteDataSource(api, pause = { })

        assertTrue(source.fetchAnimeDetail("not-an-id").isFailure)
        assertTrue(source.fetchEpisode("not-an-id").isFailure)
        assertTrue(api.calls.isEmpty())
    }
}
