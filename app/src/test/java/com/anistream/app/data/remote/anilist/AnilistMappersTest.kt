package com.anistream.app.data.remote.anilist

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class AnilistMappersTest {

    private val media: AnilistMedia = Json { ignoreUnknownKeys = true }
        .decodeFromString<AnilistEnvelope>(
            AnilistMappersTest::class.java
                .getResourceAsStream("/fixtures/anilist_media.json")!!
                .bufferedReader()
                .readText()
        )
        .data!!
        .media!!

    @Test
    fun `summary prefers the English title and maps artwork`() {
        val summary = media.toSummary()

        assertEquals("16498", summary.slug)
        assertEquals("Attack on Titan", summary.title)
        assertTrue(summary.coverUrl!!.contains("anilistcdn"))
        assertTrue(summary.bannerUrl!!.contains("banner"))
        assertEquals("25 episodes", summary.episodeLabel)
        assertEquals("8.40", summary.rating)
        assertEquals("Finished", summary.status)
        assertEquals("Wit Studio", summary.studio)
        assertEquals("2013", summary.date)
        assertEquals(listOf("Action", "Drama"), summary.genres)
    }

    @Test
    fun `description loses HTML breaks and the source credit`() {
        val synopsis = media.toSummary().synopsis!!

        assertTrue(synopsis.startsWith("Several hundred years ago"))
        assertTrue(!synopsis.contains("<br"))
        assertTrue(!synopsis.contains("(Source:"))
    }

    @Test
    fun `detail maps streaming links only and keeps official pages out`() {
        val detail = media.toDetail(episodes = emptyList(), episodesComplete = true, episodeSource = null)

        assertEquals("Attack on Titan", detail.title)
        assertEquals("進撃の巨人", detail.japaneseTitle)
        assertEquals("TV", detail.type)
        assertEquals("24 min", detail.duration)
        assertEquals("https://www.youtube.com/watch?v=LHtdKWJdif4", detail.trailerUrl)
        assertEquals(1, detail.officialLinks.size)
        assertEquals("Crunchyroll", detail.officialLinks.single().name)
        assertEquals(listOf("Action", "Drama"), detail.genres.map { it.name })
        assertNull(detail.episodeSource)
    }

    @Test
    fun `detail records the episode provider for transparency`() {
        val detail = media.toDetail(emptyList(), episodesComplete = true, episodeSource = "pahenime")
        assertEquals("pahenime", detail.episodeSource)
    }

    @Test
    fun `missing fields fall back instead of failing`() {
        val bare = AnilistMedia(id = 7)
        val summary = bare.toSummary()

        assertEquals("7", summary.slug)
        assertEquals("Untitled", summary.title)
        assertNull(summary.coverUrl)
        assertNull(summary.rating)
        assertNull(summary.status)
        assertNull(summary.episodeLabel)
        assertTrue(summary.genres.isEmpty())
    }

    @Test
    fun `enum values are humanized and unknown values pass through`() {
        assertEquals("Not yet released", humanizeEnum("NOT_YET_RELEASED"))
        assertEquals(null, humanizeEnum(null))
        assertEquals("Something odd", humanizeEnum("SOMETHING_ODD"))
    }

    @Test
    fun `schedule groups airing entries by weekday in a fixed zone`() {
        // 2026-11-29T00:00:00Z is a Sunday.
        val sunday = 1_795_910_400L
        val schedules = listOf(
            AnilistAiringSchedule(airingAt = sunday + 3_600L, episode = 1, media = media),
            AnilistAiringSchedule(airingAt = sunday + 86_400L, episode = 2, media = media.copy(id = 2))
        )

        val days = schedules.toScheduleDays(TimeZone.getTimeZone("UTC"))

        assertEquals(2, days.size)
        assertEquals("sunday", days[0].key)
        assertEquals("Sunday", days[0].label)
        assertEquals("monday", days[1].key)
        assertEquals(1, days[0].items.size)
    }
}
