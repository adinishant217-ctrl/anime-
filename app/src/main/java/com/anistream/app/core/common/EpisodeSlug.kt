package com.anistream.app.core.common

/**
 * AniStream identifies an episode by its catalogue id plus its episode number.
 *
 * The catalogue has no episode id of its own: Anivexa publishes episode
 * numbers per provider, not stable episode ids, so the number is carried inside
 * the slug. The slug is opaque to the rest of the app; only the metadata layer
 * and this helper parse it.
 */
object EpisodeSlug {

    private const val SEPARATOR = "-ep-"

    fun encode(animeId: String, number: Int): String = "$animeId$SEPARATOR$number"

    fun animeId(slug: String): String? =
        slug.substringBefore(SEPARATOR, missingDelimiterValue = "").takeIf { it.isNotBlank() }

    fun number(slug: String): Int? {
        val suffix = slug.substringAfterLast(SEPARATOR, missingDelimiterValue = "")
        if (suffix.isEmpty() || suffix == slug) return null
        return suffix.toIntOrNull()
    }
}
