package com.anistream.app.data.remote.jikan

import com.anistream.app.core.common.EpisodeSlug
import com.anistream.app.domain.model.AnimeDetail
import com.anistream.app.domain.model.AnimeSummary
import com.anistream.app.domain.model.Episode
import com.anistream.app.domain.model.Genre
import com.anistream.app.domain.model.OfficialLink
import com.anistream.app.domain.model.ScheduleDay
import java.util.Locale

private val dayOrder = listOf(
    "monday",
    "tuesday",
    "wednesday",
    "thursday",
    "friday",
    "saturday",
    "sunday"
)

/** The provider's English title is friendlier in lists, but romaji is never empty. */
internal val JikanAnime.listTitle: String
    get() = title_english?.trim()?.takeIf { it.isNotEmpty() }
        ?: title.trim().ifEmpty { "Untitled" }

internal val JikanAnime.posterUrl: String?
    get() = images?.jpg?.large_image_url
        ?: images?.webp?.large_image_url
        ?: images?.jpg?.image_url
        ?: images?.webp?.image_url

private val JikanAnime.bannerUrl: String?
    get() = trailer?.images?.maximum_image_url
        ?: trailer?.images?.large_image_url
        ?: trailer?.images?.medium_image_url

private val JikanAnime.allGenres: List<JikanNamedEntity>
    get() = (genres.orEmpty() + themes.orEmpty() + demographics.orEmpty())
        .distinctBy { it.mal_id to it.name }

fun JikanAnime.toSummary(): AnimeSummary {
    val episodeCount = episodes?.takeIf { it > 0 }
    return AnimeSummary(
        slug = mal_id.toString(),
        title = listTitle,
        coverUrl = posterUrl,
        bannerUrl = bannerUrl,
        episodeLabel = episodeCount?.let { count ->
            if (count == 1) "1 episode" else "$count episodes"
        },
        totalEpisodes = episodeCount?.toString(),
        rating = score?.let(::formatScore),
        day = broadcast?.day,
        date = aired?.from?.take(10) ?: aired?.string,
        status = status,
        studio = studios?.firstOrNull()?.name?.takeIf { it.isNotBlank() },
        synopsis = cleanSynopsis(synopsis),
        genres = allGenres.map { it.name }
    )
}

fun JikanAnime.toDetail(episodes: List<Episode>, episodesComplete: Boolean): AnimeDetail {
    val knownTotal = episodes.size.takeIf { it > 0 } ?: this.episodes?.takeIf { it > 0 }
    return AnimeDetail(
        slug = mal_id.toString(),
        title = listTitle,
        japaneseTitle = title_japanese?.takeIf { it.isNotBlank() },
        coverUrl = posterUrl,
        bannerUrl = bannerUrl,
        trailerUrl = trailer?.url?.takeIf { it.isNotBlank() }
            ?: trailer?.youtube_id?.let { "https://www.youtube.com/watch?v=$it" },
        officialLinks = streaming.orEmpty()
            .mapNotNull { link ->
                val url = link.url?.takeIf { it.startsWith("http") } ?: return@mapNotNull null
                OfficialLink(name = link.name, url = url)
            }
            .distinctBy { it.name },
        score = score?.let(::formatScore),
        producers = producers.orEmpty().map { it.name }.filter { it.isNotBlank() }
            .joinToString(", ").takeIf { it.isNotBlank() },
        type = type,
        status = status,
        totalEpisodes = knownTotal?.toString(),
        duration = duration?.takeIf { it.isNotBlank() },
        releaseDate = aired?.string?.takeIf { it.isNotBlank() }
            ?: aired?.from?.take(10),
        studio = studios.orEmpty().map { it.name }.filter { it.isNotBlank() }
            .joinToString(", ").takeIf { it.isNotBlank() },
        synopsis = cleanSynopsis(synopsis),
        genres = allGenres.map { Genre(name = it.name, slug = it.mal_id?.toString().orEmpty()) },
        episodes = episodes,
        hasBatch = false,
        episodesComplete = episodesComplete
    )
}

fun JikanNamedEntity.toGenre(): Genre = Genre(
    name = name,
    slug = mal_id?.toString().orEmpty()
)

fun JikanEpisode.toDomain(animeId: Int, fallbackNumber: Int): Episode {
    // Jikan publishes no episode-number field; the maintained deployment sets
    // mal_id to the episode number. Fall back to the entry's position in the
    // chronological list when it does not.
    val number = mal_id.takeIf { it > 0 } ?: fallbackNumber
    val rawTitle = (title ?: title_romanji)?.trim().orEmpty()
    val display = rawTitle.ifEmpty { "Episode $number" }
    return Episode(
        slug = EpisodeSlug.encode(animeId.toString(), number),
        title = display,
        number = number,
        date = aired?.take(10),
        url = url?.takeIf { it.startsWith("http") },
        displayTitle = display,
        thumbnailUrl = images?.jpg?.image_url ?: images?.webp?.image_url
    )
}

fun List<JikanAnime>.toScheduleDays(): List<ScheduleDay> {
    val grouped = groupBy { it.broadcast?.day?.trim().orEmpty() }
    val known = grouped.entries
        .filter { it.key.lowercase() in dayOrder }
        .sortedBy { dayOrder.indexOf(it.key.lowercase()) }
        .map { (day, items) ->
            ScheduleDay(
                key = day.lowercase(),
                label = day,
                items = items.map { it.toSummary() }
            )
        }
    val unknown = grouped.entries
        .filter { it.key.lowercase() !in dayOrder }
        .map { (day, items) ->
            ScheduleDay(
                key = day.lowercase().ifEmpty { "unknown" },
                label = day.ifEmpty { "No broadcast day" },
                items = items.map { it.toSummary() }
            )
        }
    return known + unknown
}

internal fun formatScore(score: Double): String =
    String.format(Locale.US, "%.2f", score)

internal fun cleanSynopsis(value: String?): String? {
    if (value.isNullOrBlank()) return null
    return value
        .replace("\r\n", "\n")
        .replace(Regex("""\n*\[Written by MAL Rewrite]\s*$"""), "")
        .trim()
        .takeIf { it.isNotEmpty() }
}
