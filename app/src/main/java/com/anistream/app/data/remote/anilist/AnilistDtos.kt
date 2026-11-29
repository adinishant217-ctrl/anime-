package com.anistream.app.data.remote.anilist

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * AniList GraphQL response shapes. Every field is nullable or defaulted: AniList
 * omits fields it has no value for, and a partially filled entry must never fail
 * to decode.
 */
@Serializable
data class AnilistEnvelope(
    val data: AnilistData? = null,
    val errors: List<AnilistGraphqlError>? = null
)

@Serializable
data class AnilistGraphqlError(
    val message: String = "",
    val status: Int? = null
)

@Serializable
data class AnilistData(
    @SerialName("Page") val page: AnilistPage? = null,
    @SerialName("Media") val media: AnilistMedia? = null,
    @SerialName("AiringSchedule") val airingSchedule: AnilistAiringSchedulePage? = null,
    @SerialName("GenreCollection") val genreCollection: List<String> = emptyList()
)

@Serializable
data class AnilistPageInfo(
    val total: Int = 0,
    val currentPage: Int = 1,
    val lastPage: Int = 1,
    val hasNextPage: Boolean = false
)

@Serializable
data class AnilistPage(
    val pageInfo: AnilistPageInfo? = null,
    val media: List<AnilistMedia> = emptyList()
)

@Serializable
data class AnilistDate(
    val year: Int? = null,
    val month: Int? = null,
    val day: Int? = null
)

@Serializable
data class AnilistTitle(
    val romaji: String? = null,
    val english: String? = null,
    val native: String? = null
)

@Serializable
data class AnilistCoverImage(
    val extraLarge: String? = null,
    val large: String? = null,
    val color: String? = null
)

@Serializable
data class AnilistTrailer(
    val id: String? = null,
    val site: String? = null,
    val thumbnail: String? = null
)

@Serializable
data class AnilistStudio(
    val name: String? = null
)

@Serializable
data class AnilistStudioConnection(
    val nodes: List<AnilistStudio> = emptyList()
)

@Serializable
data class AnilistExternalLink(
    val site: String? = null,
    val url: String? = null,
    val type: String? = null
)

@Serializable
data class AnilistMedia(
    val id: Int = 0,
    val idMal: Int? = null,
    val title: AnilistTitle? = null,
    val description: String? = null,
    val status: String? = null,
    val format: String? = null,
    val episodes: Int? = null,
    val duration: Int? = null,
    val seasonYear: Int? = null,
    val startDate: AnilistDate? = null,
    val coverImage: AnilistCoverImage? = null,
    val bannerImage: String? = null,
    val trailer: AnilistTrailer? = null,
    val genres: List<String> = emptyList(),
    val averageScore: Int? = null,
    val studios: AnilistStudioConnection? = null,
    val externalLinks: List<AnilistExternalLink> = emptyList(),
    val synonyms: List<String> = emptyList()
)

@Serializable
data class AnilistAiringSchedule(
    val airingAt: Long = 0L,
    val episode: Int = 0,
    val media: AnilistMedia? = null
)

@Serializable
data class AnilistAiringSchedulePage(
    val pageInfo: AnilistPageInfo? = null,
    val airingSchedules: List<AnilistAiringSchedule> = emptyList()
)
