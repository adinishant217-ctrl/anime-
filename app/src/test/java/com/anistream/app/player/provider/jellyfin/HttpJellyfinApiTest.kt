package com.anistream.app.player.provider.jellyfin

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.net.InetSocketAddress

/**
 * Exercises the documented Jellyfin REST calls over real HTTP against a local
 * stub server: URL shape, authorization header and response parsing. This is a
 * contract test, not evidence that a real Jellyfin server with licensed content
 * was played.
 */
class HttpJellyfinApiTest {

    private lateinit var server: HttpServer
    private lateinit var api: HttpJellyfinApi
    private lateinit var config: JellyfinConfig

    private var lastPath: String = ""
    private var lastQuery: String? = null
    private var lastAuthorization: String? = null
    private var respondWith: (String) -> Pair<Int, String> = { 200 to "{}" }

    @Before
    fun setUp() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            lastPath = exchange.requestURI.path
            lastQuery = exchange.requestURI.query
            lastAuthorization = exchange.requestHeaders.getFirst("Authorization")
            val (status, body) = respondWith(lastPath)
            val bytes = body.toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        api = HttpJellyfinApi()
        config = JellyfinConfig(
            serverUrl = "http://127.0.0.1:${server.address.port}",
            apiKey = "test-key"
        )
    }

    @After
    fun tearDown() {
        server.stop(0)
    }

    @Test
    fun `searchLibrary calls the documented Items endpoint with auth`() = runBlocking {
        respondWith = {
            200 to """
                {"Items":[
                  {"Id":"series-1","Name":"Cowboy Bebop","Type":"Series"},
                  {"Id":"movie-1","Name":"Cowboy Bebop: The Movie","Type":"Movie"}
                ],"TotalRecordCount":2}
            """.trimIndent()
        }

        val items = api.searchLibrary(config, "Cowboy Bebop")

        assertEquals("/Items", lastPath)
        assertTrue(lastQuery.orEmpty().contains("searchTerm=Cowboy"))
        assertTrue(lastQuery.orEmpty().contains("includeItemTypes=Series"))
        assertTrue(lastQuery.orEmpty().contains("recursive=true"))
        assertEquals("MediaBrowser Token=\"test-key\"", lastAuthorization)
        assertEquals(listOf("series-1", "movie-1"), items.map { it.id })
        assertEquals(listOf(false, true), items.map { it.isMovie })
    }

    @Test
    fun `listEpisodes reads index numbers and media sources`() = runBlocking {
        respondWith = {
            200 to """
                {"Items":[
                  {"Id":"ep-1","Name":"Asteroid Blues","IndexNumber":1,"ParentIndexNumber":1,
                   "MediaSources":[{"Id":"ms-1","Container":"mkv","SupportsDirectPlay":true,
                     "MediaStreams":[{"Type":"Video","Height":1080}]}]},
                  {"Id":"ep-2","Name":"Stray Dog Strut","IndexNumber":2,"ParentIndexNumber":1,
                   "MediaSources":[{"Id":"ms-2","Container":"avi","SupportsDirectPlay":false}]}
                ]}
            """.trimIndent()
        }

        val episodes = api.listEpisodes(config, "series-1")

        assertEquals("/Shows/series-1/Episodes", lastPath)
        assertEquals(2, episodes.size)
        assertEquals(1, episodes[0].indexNumber)
        assertEquals("ms-1", episodes[0].mediaSourceId)
        assertEquals("mkv", episodes[0].container)
        assertEquals(1080, episodes[0].height)
        assertNull(episodes[1].height)
        assertEquals(false, episodes[1].supportsDirectPlay)
    }

    @Test
    fun `getMovie reads a single item`() = runBlocking {
        respondWith = {
            200 to """
                {"Id":"movie-1","Name":"Cowboy Bebop: The Movie","Type":"Movie",
                 "MediaSources":[{"Id":"ms-m","Container":"mp4","SupportsDirectPlay":true}]}
            """.trimIndent()
        }

        val movie = api.getMovie(config, "movie-1")

        assertEquals("/Items/movie-1", lastPath)
        assertEquals("movie-1", movie?.id)
        assertEquals(1, movie?.indexNumber)
        assertEquals("mp4", movie?.container)
    }

    @Test
    fun `a rejected key raises an auth failure`() = runBlocking {
        respondWith = { 401 to "{}" }

        try {
            api.searchLibrary(config, "Cowboy Bebop")
            fail("Expected JellyfinAuthException")
        } catch (expected: JellyfinAuthException) {
            assertTrue(expected.message!!.contains("API key"))
        }
    }

    @Test
    fun `server errors surface as http failures`() = runBlocking {
        respondWith = { 503 to "{}" }

        try {
            api.listEpisodes(config, "series-1")
            fail("Expected JellyfinHttpException")
        } catch (expected: JellyfinHttpException) {
            assertTrue(expected.message!!.contains("503"))
        }
    }
}
