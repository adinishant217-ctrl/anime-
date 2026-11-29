package com.anistream.app.data.remote

import com.anistream.app.data.remote.anilist.AnilistApi
import com.anistream.app.data.remote.anilist.AnilistService
import com.anistream.app.data.remote.anivexa.AnivexaApi
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit
import java.util.concurrent.atomic.AtomicInteger

class AnivexaAnimeRemoteDataSourceTest {

    private lateinit var server: MockWebServer
    private lateinit var dataSource: AnivexaAnimeRemoteDataSource

    private val anivexaRequests = AtomicInteger()
    private val anilistBodies = mutableListOf<String>()
    private var anivexaResponse: () -> MockResponse = { MockResponse().setResponseCode(500) }
    private var anilistStatus: Int = 200

    private fun fixture(name: String): String =
        javaClass.getResourceAsStream("/fixtures/$name")!!.bufferedReader().readText()

    @Before
    fun setUp() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                if (path.startsWith("/episodes/")) {
                    anivexaRequests.incrementAndGet()
                    return anivexaResponse()
                }
                // AniList GraphQL: one POST path, different documents.
                val body = request.body.readUtf8()
                synchronized(anilistBodies) { anilistBodies.add(body) }
                if (anilistStatus != 200) {
                    return MockResponse().setResponseCode(anilistStatus).setBody("{}")
                }
                val payload = if (body.contains("query Browse")) {
                    fixture("anilist_search.json")
                } else {
                    fixture("anilist_media.json")
                }
                return MockResponse()
                    .setResponseCode(200)
                    .setHeader("Content-Type", "application/json")
                    .setBody(payload)
            }
        }
        server.start()

        val client = okhttp3.OkHttpClient()
        val anilistApi = Retrofit.Builder()
            .baseUrl(server.url("/"))
            .client(client)
            .build()
            .create(AnilistApi::class.java)
        val anivexaApi = Retrofit.Builder()
            .baseUrl("http://localhost/")
            .client(client)
            .build()
            .create(AnivexaApi::class.java)

        dataSource = AnivexaAnimeRemoteDataSource(
            anilist = AnilistService(anilistApi),
            anivexa = anivexaApi,
            baseUrlProvider = { server.url("/").toString() }
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `search maps AniList results and reports paging`() = runTest {
        val result = dataSource.search("attack on titan").getOrThrow()

        assertEquals("attack on titan", result.query)
        assertEquals(41, result.total)
        assertEquals(listOf("16498", "209939"), result.items.map { it.slug })
        assertEquals("Attack on Titan", result.items.first().title)
        assertTrue(anilistBodies.last().contains("\"search\""))
    }

    @Test
    fun `search is cached in memory`() = runTest {
        dataSource.search("attack on titan").getOrThrow()
        dataSource.search("attack on titan").getOrThrow()

        assertEquals(1, anilistBodies.size)
    }

    @Test
    fun `detail merges AniList metadata with the Anivexa episode list`() = runTest {
        anivexaResponse = {
            MockResponse().setResponseCode(200).setBody(fixture("anivexa_episodes.json"))
        }

        val detail = dataSource.fetchAnimeDetail("16498").getOrThrow()

        assertEquals("Attack on Titan", detail.title)
        assertEquals("pahenime", detail.episodeSource)
        assertEquals(3, detail.episodes.size)
        assertEquals(listOf(1, 2, 3), detail.episodes.map { it.number })
        assertEquals("16498-ep-1", detail.episodes.first().slug)
        assertTrue(detail.episodes.first().dubbed)
        assertEquals("Crunchyroll", detail.officialLinks.single().name)
        assertEquals(1, anivexaRequests.get())
    }

    @Test
    fun `a failing Anivexa server still returns the title without invented episodes`() = runTest {
        anivexaResponse = { MockResponse().setResponseCode(503).setBody("upstream down") }

        val detail = dataSource.fetchAnimeDetail("16498").getOrThrow()

        assertEquals("Attack on Titan", detail.title)
        assertTrue(detail.episodes.isEmpty())
        assertNull(detail.episodeSource)
    }

    @Test
    fun `an unconfigured Anivexa address is not an error and makes no request`() = runTest {
        val offline = AnivexaAnimeRemoteDataSource(
            anilist = AnilistService(
                Retrofit.Builder()
                    .baseUrl(server.url("/"))
                    .client(okhttp3.OkHttpClient())
                    .build()
                    .create(AnilistApi::class.java)
            ),
            anivexa = Retrofit.Builder()
                .baseUrl("http://localhost/")
                .client(okhttp3.OkHttpClient())
                .build()
                .create(AnivexaApi::class.java),
            baseUrlProvider = { "" }
        )

        val detail = offline.fetchAnimeDetail("16498").getOrThrow()

        assertEquals("Attack on Titan", detail.title)
        assertTrue(detail.episodes.isEmpty())
        assertEquals(0, anivexaRequests.get())
    }

    @Test
    fun `AniList HTTP failure becomes a readable failure`() = runTest {
        anilistStatus = 503

        val result = dataSource.search("anything")

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()!!.message!!.contains("AniList"))
    }

    @Test
    fun `a non numeric slug is rejected before any request`() = runTest {
        val result = dataSource.fetchAnimeDetail("one-piece-sub-indo")

        assertTrue(result.isFailure)
        assertTrue(anilistBodies.isEmpty())
    }

    @Test
    fun `browse requests carry status and sort variables`() = runTest {
        val page = dataSource.fetchOngoing(1).getOrThrow()

        assertEquals(listOf("16498", "209939"), page.items.map { it.slug })
        assertTrue(page.hasNext)
        val body = anilistBodies.last()
        assertTrue(body.contains("RELEASING"))
        assertTrue(body.contains("POPULARITY_DESC"))
    }
}
