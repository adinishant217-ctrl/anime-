package com.anistream.app.data.remote.jikan

import kotlinx.serialization.Serializable

/**
 * DTOs for the Jikan v4 response schema, as served by the maintained Tenrai
 * deployment (https://api.tenrai.org/v1). Every field the upstream service can
 * omit is nullable or defaulted so a partially filled entry never fails to
 * decode.
 */
@Serializable
data class JikanPagination(
    val last_visible_page: Int = 1,
    val has_next_page: Boolean = false,
    val current_page: Int = 1,
    val items: JikanPaginationItems? = null
)

@Serializable
data class JikanPaginationItems(
    val count: Int = 0,
    val total: Int = 0,
    val per_page: Int = 0
)

@Serializable
data class JikanEnvelope<T>(
    val pagination: JikanPagination? = null,
    val data: T? = null
)

@Serializable
data class JikanImageSet(
    val image_url: String? = null,
    val small_image_url: String? = null,
    val medium_image_url: String? = null,
    val large_image_url: String? = null,
    val maximum_image_url: String? = null
)

@Serializable
data class JikanImages(
    val jpg: JikanImageSet? = null,
    val webp: JikanImageSet? = null
)

@Serializable
data class JikanNamedEntity(
    val mal_id: Int? = null,
    val type: String? = null,
    val name: String = "",
    val url: String? = null,
    val count: Int? = null
)

@Serializable
data class JikanDateParts(
    val day: Int? = null,
    val month: Int? = null,
    val year: Int? = null
)

@Serializable
data class JikanAiredProp(
    val from: JikanDateParts? = null,
    val to: JikanDateParts? = null
)

@Serializable
data class JikanAired(
    val from: String? = null,
    val to: String? = null,
    val prop: JikanAiredProp? = null,
    val string: String? = null
)

@Serializable
data class JikanBroadcast(
    val day: String? = null,
    val time: String? = null,
    val timezone: String? = null,
    val string: String? = null
)

@Serializable
data class JikanTrailer(
    val youtube_id: String? = null,
    val url: String? = null,
    val embed_url: String? = null,
    val images: JikanImageSet? = null
)

@Serializable
data class JikanRelation(
    val relation: String = "",
    val entry: List<JikanNamedEntity>? = null
)

@Serializable
data class JikanAnime(
    val mal_id: Int = 0,
    val url: String? = null,
    val images: JikanImages? = null,
    val trailer: JikanTrailer? = null,
    val title: String = "",
    val title_english: String? = null,
    val title_japanese: String? = null,
    val title_synonyms: List<String>? = null,
    val type: String? = null,
    val source: String? = null,
    val episodes: Int? = null,
    val status: String? = null,
    val airing: Boolean = false,
    val aired: JikanAired? = null,
    val duration: String? = null,
    val rating: String? = null,
    val score: Double? = null,
    val scored_by: Int? = null,
    val rank: Int? = null,
    val popularity: Int? = null,
    val members: Int? = null,
    val favorites: Int? = null,
    val synopsis: String? = null,
    val background: String? = null,
    val season: String? = null,
    val year: Int? = null,
    val broadcast: JikanBroadcast? = null,
    val producers: List<JikanNamedEntity>? = null,
    val licensors: List<JikanNamedEntity>? = null,
    val studios: List<JikanNamedEntity>? = null,
    val genres: List<JikanNamedEntity>? = null,
    val explicit_genres: List<JikanNamedEntity>? = null,
    val themes: List<JikanNamedEntity>? = null,
    val demographics: List<JikanNamedEntity>? = null,
    val relations: List<JikanRelation>? = null,
    val streaming: List<JikanNamedEntity>? = null,
    val external: List<JikanNamedEntity>? = null,
    val moreinfo: String? = null
)

@Serializable
data class JikanEpisode(
    val mal_id: Int = 0,
    val url: String? = null,
    val title: String? = null,
    val title_japanese: String? = null,
    val title_romanji: String? = null,
    val duration: Int? = null,
    val aired: String? = null,
    val score: Double? = null,
    val filler: Boolean = false,
    val recap: Boolean = false,
    val forum_url: String? = null,
    val images: JikanImages? = null
)
