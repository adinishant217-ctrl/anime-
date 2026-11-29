package com.anistream.app.data.remote.anivexa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AnivexaEpisodeParserTest {

    private fun fixture(): String =
        AnivexaEpisodeParserTest::class.java
            .getResourceAsStream("/fixtures/anivexa_episodes.json")!!
            .bufferedReader()
            .readText()

    private val anilistId = 16498

    @Test
    fun `parses a real Anivexa payload and merges sub and dub`() {
        val providers = AnivexaEpisodeParser.parse(fixture(), anilistId, listOf("pahenime"))
        val provider = AnivexaEpisodeParser.selectPrimary(providers)!!

        assertEquals("pahenime", provider.provider)
        assertEquals("Attack on Titan", provider.seriesTitle)
        assertEquals(3, provider.episodes.size)
        assertTrue(provider.hasEpisodes)

        val first = provider.episodes.first()
        assertEquals(1.0, first.number, 0.0)
        assertEquals("To You, 2000 Years in the Future: The Fall of Zhiganshina (1)", first.title)
        assertTrue(first.subtitled)
        assertTrue(first.dubbed)
        assertEquals(1560, first.durationSeconds)
        assertTrue(first.image!!.startsWith("https://"))
    }

    @Test
    fun `maps to domain episodes keyed by AniList id`() {
        val provider = AnivexaEpisodeParser.selectPrimary(
            AnivexaEpisodeParser.parse(fixture(), anilistId)
        )!!
        val episodes = provider.toDomainEpisodes(anilistId)

        assertEquals(3, episodes.size)
        assertEquals(listOf(1, 2, 3), episodes.map { it.number })
        assertEquals("$anilistId-ep-1", episodes.first().slug)
        assertTrue(episodes.first().subtitled)
        assertTrue(episodes.first().dubbed)
        assertNull(episodes.first().url)
    }

    @Test
    fun `a provider error object is reported instead of throwing`() {
        val body = """
            {"page":1,"type":"filtered","anihq":{"error":"AniHQ HTTP 403","stack":"..."}}
        """.trimIndent()

        val providers = AnivexaEpisodeParser.parse(body, anilistId)
        assertEquals(1, providers.size)
        assertEquals("anihq", providers.first().provider)
        assertFalse(providers.first().hasEpisodes)
        assertEquals("AniHQ HTTP 403", providers.first().error)
        assertNull(AnivexaEpisodeParser.selectPrimary(providers))
    }

    @Test
    fun `empty provider lists and an empty body are not an error`() {
        val body = """
            {"page":1,"type":"filtered","pahenime":{"meta":{"title":"Attack on Titan"},
            "episodes":{"sub":[],"dub":[],"raw":[]}}}
        """.trimIndent()

        assertTrue(AnivexaEpisodeParser.parse("", anilistId).isEmpty())
        assertTrue(AnivexaEpisodeParser.parse("not json", anilistId).isEmpty())
        val providers = AnivexaEpisodeParser.parse(body, anilistId)
        assertNull(AnivexaEpisodeParser.selectPrimary(providers))
    }

    @Test
    fun `episodes for a different AniList id are discarded`() {
        val body = """
            {"type":"filtered","pahenime":{"meta":{"title":"Wrong season"},
            "episodes":{"sub":[{"id":"watch/pahenime/99999/sub/pahenime-1","number":1,
            "title":"Wrong"}],"dub":[]}}}
        """.trimIndent()

        val providers = AnivexaEpisodeParser.parse(body, anilistId)
        assertNull(AnivexaEpisodeParser.selectPrimary(providers))
        assertTrue(providers.first().error!!.contains("different AniList id"))
    }

    @Test
    fun `fractional numbers are floored and never duplicated`() {
        val body = """
            {"type":"filtered","pahenime":{"meta":{"title":"Specials"},
            "episodes":{"sub":[
              {"id":"watch/pahenime/16498/sub/pahenime-1","number":1,"title":"One"},
              {"id":"watch/pahenime/16498/sub/pahenime-1.5","number":1.5,"title":"Half"},
              {"id":"watch/pahenime/16498/sub/pahenime-2","number":2,"title":"Two"}
            ],"dub":[]}}}
        """.trimIndent()

        val episodes = AnivexaEpisodeParser
            .selectPrimary(AnivexaEpisodeParser.parse(body, anilistId))!!
            .toDomainEpisodes(anilistId)

        assertEquals(listOf(1, 2), episodes.map { it.number })
        assertEquals("One", episodes.first().displayTitle)
    }

    @Test
    fun `preference order decides which provider numbering is published`() {
        val body = """
            {"type":"filtered",
             "animeheaven":{"meta":{"title":"Attack on Titan"},"episodes":{"sub":[
               {"id":"watch/animeheaven/16498/sub/animeheaven-1","number":1,"title":"AH 1"},
               {"id":"watch/animeheaven/16498/sub/animeheaven-2","number":2,"title":"AH 2"}],
               "dub":[]}},
             "pahenime":{"meta":{"title":"Attack on Titan"},"episodes":{"sub":[
               {"id":"watch/pahenime/16498/sub/pahenime-1","number":1,"title":"PH 1"}],
               "dub":[]}}}
        """.trimIndent()

        val providers = AnivexaEpisodeParser.parse(
            body,
            anilistId,
            listOf("pahenime", "animeheaven")
        )
        val selected = AnivexaEpisodeParser.selectPrimary(providers)!!

        assertEquals("pahenime", selected.provider)
        assertEquals(1, selected.episodes.size)
    }

    @Test
    fun `dub only episodes keep their audio flag`() {
        val body = """
            {"type":"filtered","pahenime":{"meta":{"title":"Dub only"},
            "episodes":{"sub":[],"dub":[
              {"id":"watch/pahenime/16498/dub/pahenime-1","number":1,"title":"Dub 1"}]}}}
        """.trimIndent()

        val episode = AnivexaEpisodeParser
            .selectPrimary(AnivexaEpisodeParser.parse(body, anilistId))!!
            .toDomainEpisodes(anilistId)
            .single()

        assertFalse(episode.subtitled)
        assertTrue(episode.dubbed)
    }
}
