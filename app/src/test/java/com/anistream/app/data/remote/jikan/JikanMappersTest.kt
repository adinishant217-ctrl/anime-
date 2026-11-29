package com.anistream.app.data.remote.jikan

import com.anistream.app.core.common.EpisodeSlug
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JikanMappersTest {

    private val json = Json { ignoreUnknownKeys = true }

    private fun fixture(name: String): String =
        checkNotNull(javaClass.classLoader?.getResourceAsStream("fixtures/$name")) {
            "Missing fixture $name"
        }.bufferedReader().use { it.readText() }

    private fun anime(name: String): List<JikanAnime> =
        json.decodeFromString<JikanEnvelope<List<JikanAnime>>>(fixture(name)).data.orEmpty()

    @Test
    fun `search results keep real titles, mal ids and poster urls`() {
        val items = anime("search_old_anime.json").map { it.toSummary() }

        assertTrue(items.isNotEmpty())
        val first = items.first()
        assertTrue(first.slug.toInt() > 0)
        assertTrue(first.title.isNotBlank())
        assertNotNull(first.coverUrl)
        assertTrue(first.coverUrl!!.startsWith("https://cdn.myanimelist.net/"))
        assertNotNull(first.rating)
        assertTrue(first.genres.isNotEmpty())
        assertFalse(first.synopsis.orEmpty().contains("[Written by MAL Rewrite]"))
    }

    @Test
    fun `season listing exposes airing day and episode count`() {
        val items = anime("season_now.json").map { it.toSummary() }

        assertTrue(items.isNotEmpty())
        assertTrue(items.any { it.day != null })
        assertTrue(items.any { it.episodeLabel != null })
    }

    @Test
    fun `genres keep the mal id as the browse slug`() {
        val genres = json
            .decodeFromString<JikanEnvelope<List<JikanNamedEntity>>>(fixture("genres.json"))
            .data.orEmpty()
            .map { it.toGenre() }

        assertTrue(genres.size >= 50)
        assertTrue(genres.all { it.slug.toIntOrNull() != null })
        assertTrue(genres.any { it.name == "Action" })
    }

    @Test
    fun `detail carries episodes, a wide header and official links`() {
        val envelope = json.decodeFromString<JikanEnvelope<JikanAnime>>(fixture("anime_full.json"))
        val dto = checkNotNull(envelope.data)
        val episodes = json
            .decodeFromString<JikanEnvelope<List<JikanEpisode>>>(fixture("anime_episodes.json"))
            .data.orEmpty()
            .mapIndexed { index, episode -> episode.toDomain(dto.mal_id, index + 1) }

        val detail = dto.toDetail(episodes = episodes, episodesComplete = true)

        assertEquals(dto.mal_id.toString(), detail.slug)
        assertEquals(26, detail.episodes.size)
        assertEquals("1-ep-1", detail.episodes.first().slug)
        assertEquals("1-ep-26", detail.episodes.last().slug)
        assertEquals(1, EpisodeSlug.number(detail.episodes.first().slug))
        assertTrue(detail.episodes.all { it.number > 0 })
        assertEquals(detail.episodes.size, detail.episodes.distinctBy { it.number }.size)
        assertNotNull(detail.bannerUrl)
        assertNotNull(detail.trailerUrl)
        assertTrue(detail.officialLinks.any { it.name == "Crunchyroll" })
        assertTrue(detail.officialLinks.all { it.url.startsWith("http") })
        assertEquals("26", detail.totalEpisodes)
        assertNotNull(detail.synopsis)
        assertFalse(detail.genres.isEmpty())
    }

    @Test
    fun `schedule groups titles by broadcast day in week order`() {
        val days = anime("season_now.json").toScheduleDays()

        assertTrue(days.isNotEmpty())
        val known = days.filter { it.key in listOf("monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday") }
        val order = listOf("monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday")
        assertEquals(known.sortedBy { order.indexOf(it.key) }, known)
        assertTrue(days.flatMap { it.items }.all { it.slug.isNotBlank() })
    }

    @Test
    fun `episode without a mal id falls back to its list position`() {
        val dto = JikanEpisode(mal_id = 0, title = "Special")
        val episode = dto.toDomain(animeId = 21, fallbackNumber = 7)

        assertEquals(7, episode.number)
        assertEquals("21-ep-7", episode.slug)
        assertEquals("Special", episode.displayTitle)
    }

    @Test
    fun `score is rendered with two decimals`() {
        assertEquals("8.75", formatScore(8.748))
        assertEquals("7.00", formatScore(7.0))
    }
}
