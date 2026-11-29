package com.anistream.app.player.provider.jellyfin

import java.text.Normalizer

/**
 * Pure matching helpers between MyAnimeList/Jikan titles and a Jellyfin library.
 *
 * Series names in a personal library rarely match the catalogue exactly
 * ("Shingeki no Kyojin" vs "Attack on Titan", "… Season 2" suffixes), so the
 * match is deliberately conservative: an exact normalized match wins, then
 * containment, then a strong token overlap. When nothing is convincing the
 * provider reports "not in your library" instead of guessing.
 */
internal object JellyfinMatching {

    fun normalize(raw: String): String {
        val decomposed = Normalizer.normalize(raw, Normalizer.Form.NFD)
        return decomposed
            .replace(Regex("\\p{Mn}+"), "")
            .lowercase()
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()
    }

    fun score(libraryTitle: String, catalogueTitle: String): Double {
        val left = normalize(libraryTitle)
        val right = normalize(catalogueTitle)
        if (left.isEmpty() || right.isEmpty()) return 0.0
        if (left == right) return 1.0
        if (left.contains(right) || right.contains(left)) {
            val shorter = minOf(left.length, right.length).toDouble()
            val longer = maxOf(left.length, right.length).toDouble()
            return 0.75 + 0.2 * (shorter / longer)
        }
        val leftTokens = left.split(' ').filter { it.isNotBlank() }.toSet()
        val rightTokens = right.split(' ').filter { it.isNotBlank() }.toSet()
        if (leftTokens.isEmpty() || rightTokens.isEmpty()) return 0.0
        val shared = leftTokens.intersect(rightTokens).size.toDouble()
        val union = leftTokens.union(rightTokens).size.toDouble()
        return shared / union
    }

    /** Best series match above [MIN_SCORE], or null when the library has nothing convincing. */
    fun pickSeries(
        items: List<JellyfinItem>,
        catalogueTitle: String,
        minScore: Double = MIN_SCORE
    ): JellyfinItem? = items
        .map { item -> item to score(item.name, catalogueTitle) }
        .filter { (_, value) -> value >= minScore }
        .maxByOrNull { (_, value) -> value }
        ?.first

    /**
     * Picks the file for an episode number. Absolute numbering is preferred;
     * when several seasons contain the same index the first season wins, which
     * is the common case for single-cour titles.
     */
    fun pickEpisode(episodes: List<JellyfinEpisode>, episodeNumber: Int): JellyfinEpisode? {
        val candidates = episodes.filter { it.indexNumber == episodeNumber }
        if (candidates.isEmpty()) return null
        return candidates.minWithOrNull(
            compareBy(
                { it.seasonNumber ?: Int.MAX_VALUE },
                { it.id }
            )
        )
    }

    const val MIN_SCORE = 0.6
}
