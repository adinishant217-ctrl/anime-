package com.anistream.app.player.provider.jellyfin

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * Exercises the documented Jellyfin REST calls over real HTTP against a local
 * stub server: URL shape, authorization header and response parsing. This is a
 * contract test; it is not evidence that a real Jellyfin server with licensed
 * content was played.
 */
class HttpJellyfinApiTest {

    private lateinit var server: MockWebServer
    private lateinit var api: HttpJellyfinApi
    private lateinit var config: JellyfinConfig

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        api = HttpJellyfinApi()
        config = JellyfinConfig(
            serverUrl = server.url("/").toString().trimEnd('/'),
            apiKey = "test-key"
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun respond(code: Int, body: String) {
        server.enqueue(
            MockResponse()
                .setResponseCode(code)
                .addHeader("Content-Type", "application/json")
                .setBody(body)
        )
    }

    @Test
    fun `searchLibrary calls the documented Items endpoint with auth`() = runBlocking {
        respond(
            200,
            """
            {"Items":[
              {"Id":"series-1","Name":"Cowboy Bebop","Type":"Series"},
              {"Id":"movie-1","Name":"Cowboy Bebop: The Movie","Type":"Movie"}
            ],"TotalRecordCount":2}
            """.trimIndent()
        )

        val items = api.searchLibrary(config, "Cowboy Bebop")
        val request = server.takeRequest()

        assertEquals("/Items", request.path?.substringBefore('?'))
        val query = request.requestUrl?.queryParameter("searchTerm")
        assertEquals("Cowboy Bebop", query)
        assertEquals("Series,Movie", request.requestUrl?.queryParameter("includeItemTypes"))
        assertEquals("true", request.requestUrl?.queryParameter("recursive"))
        assertEquals("MediaBrowser Token=\"test-key\"", request.getHeader("Authorization"))
        assertEquals(listOf("series-1", "movie-1"), items.map { it.id })
        assertEquals(listOf(false, true), items.map { it.isMovie })
    }

    @Test
    fun `listEpisodes reads index numbers and media sources`() = runBlocking {
        respond(
            200,
            """
            {"Items":[
              {"Id":"ep-1","Name":"Asteroid Blues","IndexNumber":1,"ParentIndexNumber":1,
               "MediaSources":[{"Id":"ms-1","Container":"mkv","SupportsDirectPlay":true,
                 "MediaStreams":[{"Type":"Video","Height":1080}]}]},
              {"Id":"ep-2","Name":"Stray Dog Strut","IndexNumber":2,"ParentIndexNumber":1,
               "MediaSources":[{"Id":"ms-2","Container":"avi","SupportsDirectPlay":false}]}
            ]}
            """.trimIndent()
        )

        val episodes = api.listEpisodes(config, "series-1")
        val request = server.takeRequest()

        assertEquals("/Shows/series-1/Episodes", request.path?.substringBefore('?'))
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
        respond(
            200,
            """
            {"Id":"movie-1","Name":"Cowboy Bebop: The Movie","Type":"Movie",
             "MediaSources":[{"Id":"ms-m","Container":"mp4","SupportsDirectPlay":true}]}
            """.trimIndent()
        )

        val movie = api.getMovie(config, "movie-1")
        val request = server.takeRequest()

        assertEquals("/Items/movie-1", request.path?.substringBefore('?'))
        assertEquals("movie-1", movie?.id)
        assertEquals(1, movie?.indexNumber)
        assertEquals("mp4", movie?.container)
    }

    @Test
    fun `a rejected key raises an auth failure`() = runBlocking {
        respond(401, "{}")

        try {
            api.searchLibrary(config, "Cowboy Bebop")
            fail("Expected JellyfinAuthException")
        } catch (expected: JellyfinAuthException) {
            assertTrue(expected.message!!.contains("API key"))
        }
    }

    @Test
    fun `server errors surface as http failures`() = runBlocking {
        respond(503, "{}")

        try {
            api.listEpisodes(config, "series-1")
            fail("Expected JellyfinHttpException")
        } catch (expected: JellyfinHttpException) {
            assertTrue(expected.message!!.contains("503"))
        }
    }
}
