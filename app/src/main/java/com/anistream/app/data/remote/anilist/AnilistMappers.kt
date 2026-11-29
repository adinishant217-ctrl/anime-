package com.anistream.app.data.remote.anilist

import com.anistream.app.domain.model.AnimeDetail
import com.anistream.app.domain.model.AnimeSummary
import com.anistream.app.domain.model.Episode
import com.anistream.app.domain.model.Genre
import com.anistream.app.domain.model.OfficialLink
import com.anistream.app.domain.model.ScheduleDay
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/** Titles are matched on romaji first, then English, then the native title. */
internal val AnilistMedia.canonicalTitle: String
    get() = title?.romaji?.trim()?.takeIf { it.isNotEmpty() }
        ?: title?.english?.trim()?.takeIf { it.isNotEmpty() }
        ?: title?.native?.trim()?.takeIf { it.isNotEmpty() }
        ?: "Untitled"

/** The English title is friendlier in lists when AniList has one. */
internal val AnilistMedia.displayTitle: String
    get() = title?.english?.trim()?.takeIf { it.isNotEmpty() } ?: canonicalTitle

internal val AnilistMedia.posterUrl: String?
    get() = coverImage?.extraLarge?.takeIf { it.startsWith("http") }
        ?: coverImage?.large?.takeIf { it.startsWith("http") }

internal val AnilistMedia.artworkUrl: String?
    get() = bannerImage?.takeIf { it.startsWith("http") }
        ?: trailer?.thumbnail?.takeIf { it.startsWith("http") }

private val AnilistMedia.studioNames: List<String>
    get() = studios?.nodes.orEmpty()
        .mapNotNull { it.name?.trim()?.takeIf(String::isNotEmpty) }
        .distinct()

private val AnilistMedia.streamingLinks: List<OfficialLink>
    get() = externalLinks
        .filter { it.type.equals("STREAMING", ignoreCase = true) }
        .mapNotNull { link ->
            val site = link.site?.trim()?.takeIf(String::isNotEmpty) ?: return@mapNotNull null
            val url = link.url?.trim()?.takeIf { it.startsWith("http") } ?: return@mapNotNull null
            OfficialLink(name = site, url = url)
        }
        .distinctBy { it.name to it.url }

/**
 * AniList reports enums in upper snake case. The UI shows sentence case
 * ("Not yet released"), keeps format acronyms ("TV", "OVA"), and passes an
 * unknown enum through as words rather than replacing it with a guess.
 */
internal fun humanizeEnum(value: String?): String? {
    val raw = value?.trim()?.takeIf(String::isNotEmpty) ?: return null
    return raw.split('_')
        .filter { it.isNotEmpty() }
        .mapIndexed { index, word ->
            val lowered = word.lowercase(Locale.US)
            when {
                word in FORMAT_ACRONYMS -> word
                index == 0 -> lowered.replaceFirstChar { it.uppercase(Locale.US) }
                else -> lowered
            }
        }
        .joinToString(" ")
}

private val FORMAT_ACRONYMS = setOf("TV", "OVA", "ONA", "PV", "CM")

/** AniList descriptions carry a trailing source credit and HTML line breaks. */
internal fun cleanDescription(value: String?): String? {
    if (value.isNullOrBlank()) return null
    return value
        .replace(Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE), "\n")
        .replace(Regex("""<[^>]+>"""), "")
        .replace("&quot;", "\"")
        .replace("&amp;", "&")
        .replace("&#039;", "'")
        .replace(Regex("""\n*\(Source:[^)]*\)\s*$"""), "")
        .replace(Regex("""\n{3,}"""), "\n\n")
        .trim()
        .takeIf { it.isNotEmpty() }
}

fun AnilistMedia.toSummary(): AnimeSummary {
    val knownEpisodes = episodes?.takeIf { it > 0 }
    return AnimeSummary(
        slug = id.toString(),
        title = displayTitle,
        coverUrl = posterUrl,
        bannerUrl = artworkUrl,
        episodeLabel = knownEpisodes?.let { count ->
            if (count == 1) "1 episode" else "$count episodes"
        },
        totalEpisodes = knownEpisodes?.toString(),
        rating = averageScore?.takeIf { it > 0 }?.let { formatScore(it / 10.0) },
        date = startDate?.year?.toString() ?: seasonYear?.toString(),
        status = humanizeEnum(status),
        studio = studioNames.firstOrNull(),
        synopsis = cleanDescription(description),
        genres = genres.distinct()
    )
}

fun AnilistMedia.toDetail(
    episodes: List<Episode>,
    episodesComplete: Boolean,
    episodeSource: String?
): AnimeDetail {
    val knownTotal = episodes.size.takeIf { it > 0 } ?: this.episodes?.takeIf { it > 0 }
    return AnimeDetail(
        slug = id.toString(),
        title = displayTitle,
        japaneseTitle = title?.native?.trim()?.takeIf { it.isNotEmpty() },
        coverUrl = posterUrl,
        bannerUrl = artworkUrl,
        trailerUrl = trailer?.id?.takeIf { it.isNotBlank() && trailer.site.equals("youtube", true) }
            ?.let { "https://www.youtube.com/watch?v=$it" },
        officialLinks = streamingLinks,
        score = averageScore?.takeIf { it > 0 }?.let { formatScore(it / 10.0) },
        type = humanizeEnum(format),
        status = humanizeEnum(status),
        totalEpisodes = knownTotal?.toString(),
        duration = duration?.takeIf { it > 0 }?.let { "$it min" },
        releaseDate = startDate?.year?.toString() ?: seasonYear?.toString(),
        studio = studioNames.joinToString(", ").takeIf { it.isNotBlank() },
        synopsis = cleanDescription(description),
        genres = genres.distinct().map { Genre(name = it, slug = it) },
        episodes = episodes,
        hasBatch = false,
        episodesComplete = episodesComplete,
        episodeSource = episodeSource
    )
}

/** Airing entries grouped by weekday, in the order [dayOrder] defines. */
fun List<AnilistAiringSchedule>.toScheduleDays(
    zone: TimeZone = TimeZone.getDefault()
): List<ScheduleDay> {
    val grouped = mutableMapOf<String, MutableList<AnimeSummary>>()
    forEach { schedule ->
        val media = schedule.media ?: return@forEach
        if (media.id <= 0) return@forEach
        if (schedule.airingAt <= 0L) return@forEach
        val calendar = Calendar.getInstance(zone).apply { timeInMillis = schedule.airingAt * 1_000L }
        val day = dayOrder[calendar.get(Calendar.DAY_OF_WEEK) - 1]
        grouped.getOrPut(day) { mutableListOf() }.add(media.toSummary())
    }
    return dayOrder.mapNotNull { day ->
        val items = grouped[day]?.distinctBy { it.slug } ?: return@mapNotNull null
        ScheduleDay(key = day, label = dayLabel(day), items = items)
    }
}

private val dayOrder = listOf(
    "sunday",
    "monday",
    "tuesday",
    "wednesday",
    "thursday",
    "friday",
    "saturday"
)

private fun dayLabel(key: String): String =
    key.replaceFirstChar { it.uppercase(Locale.US) }

internal fun formatScore(score: Double): String = String.format(Locale.US, "%.2f", score)
