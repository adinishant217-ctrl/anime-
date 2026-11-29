package com.anistream.app.player.provider.jellyfin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JellyfinMatchingTest {

    private fun series(id: String, name: String) = JellyfinItem(id, name, isMovie = false)

    private fun episode(
        id: String,
        index: Int?,
        season: Int? = 1,
        container: String? = "mkv",
        height: Int? = 1080
    ) = JellyfinEpisode(
        id = id,
        name = "Episode $index",
        indexNumber = index,
        seasonNumber = season,
        mediaSourceId = "source-$id",
        container = container,
        height = height,
        supportsDirectPlay = true
    )

    @Test
    fun `normalize strips punctuation, accents and case`() {
        assertEquals("shingeki no kyojin", JellyfinMatching.normalize("Shingeki no Kyōjin"))
        assertEquals("re zero starting life", JellyfinMatching.normalize("Re:Zero - Starting Life"))
    }

    @Test
    fun `exact title wins over a partial candidate`() {
        val library = listOf(
            series("1", "Cowboy Bebop: The Movie"),
            series("2", "Cowboy Bebop")
        )

        assertEquals("2", JellyfinMatching.pickSeries(library, "Cowboy Bebop")?.id)
    }

    @Test
    fun `containment matches a season suffix`() {
        val library = listOf(series("1", "Attack on Titan Season 2"))

        assertEquals("1", JellyfinMatching.pickSeries(library, "Attack on Titan")?.id)
    }

    @Test
    fun `unrelated title is rejected instead of guessed`() {
        val library = listOf(series("1", "SpongeBob SquarePants"), series("2", "Naruto"))

        assertNull(JellyfinMatching.pickSeries(library, "Cowboy Bebop"))
    }

    @Test
    fun `pickSeries respects the minimum score`() {
        val library = listOf(series("1", "Naruto Shippuden"))
        val score = JellyfinMatching.score("Naruto Shippuden", "Naruto")

        assertTrue(score > JellyfinMatching.MIN_SCORE)
        assertEquals("1", JellyfinMatching.pickSeries(library, "Naruto")?.id)
    }

    @Test
    fun `episode number selects the matching file`() {
        val episodes = listOf(episode("a", 1), episode("b", 2), episode("c", 3))

        assertEquals("b", JellyfinMatching.pickEpisode(episodes, 2)?.id)
    }

    @Test
    fun `missing episode number returns null`() {
        val episodes = listOf(episode("a", 1), episode("b", 2))

        assertNull(JellyfinMatching.pickEpisode(episodes, 7))
    }

    @Test
    fun `episodes without an index number are never matched`() {
        val episodes = listOf(episode("a", null), episode("b", null))

        assertNull(JellyfinMatching.pickEpisode(episodes, 1))
    }

    @Test
    fun `duplicate indexes across seasons prefer the earliest season`() {
        val episodes = listOf(
            episode("s2e1", 1, season = 2),
            episode("s1e1", 1, season = 1)
        )

        assertEquals("s1e1", JellyfinMatching.pickEpisode(episodes, 1)?.id)
    }
}
