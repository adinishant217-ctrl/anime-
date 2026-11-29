package com.anistream.app.player.provider.jellyfin

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/** One series (or movie) in the user's library. */
data class JellyfinItem(
    val id: String,
    val name: String,
    val isMovie: Boolean
)

/** One episode file in the user's library. */
data class JellyfinEpisode(
    val id: String,
    val name: String,
    val indexNumber: Int?,
    val seasonNumber: Int?,
    val mediaSourceId: String?,
    val container: String?,
    val height: Int?,
    val supportsDirectPlay: Boolean
)

/**
 * Read-only subset of the official Jellyfin API
 * (https://api.jellyfin.org/#tag/Items, #tag/TvShows, #tag/Videos).
 */
interface JellyfinApi {
    suspend fun searchLibrary(
        config: JellyfinConfig,
        query: String
    ): List<JellyfinItem>

    suspend fun listEpisodes(
        config: JellyfinConfig,
        seriesId: String
    ): List<JellyfinEpisode>

    suspend fun getMovie(
        config: JellyfinConfig,
        itemId: String
    ): JellyfinEpisode?
}

class JellyfinAuthException :
    IOException("Jellyfin rejected the API key. Check it in Jellyfin's Dashboard -> API Keys.")

class JellyfinHttpException(status: Int, path: String) :
    IOException("Jellyfin answered HTTP $status for $path.")

/**
 * Thin OkHttp client for the documented endpoints. It intentionally shares no
 * connection pool, cache or interceptors with the Jikan metadata client.
 */
class HttpJellyfinApi(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()
) : JellyfinApi {

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        isLenient = true
    }

    override suspend fun searchLibrary(
        config: JellyfinConfig,
        query: String
    ): List<JellyfinItem> = withContext(Dispatchers.IO) {
        val url = baseUrl(config).newBuilder()
            .addPathSegments("Items")
            .addQueryParameter("searchTerm", query)
            .addQueryParameter("includeItemTypes", "Series,Movie")
            .addQueryParameter("recursive", "true")
            .addQueryParameter("limit", "12")
            .addQueryParameter("enableImages", "false")
            .addQueryParameter("fields", "ProductionYear")
            .build()
        val body = get(config, url)
        val response = json.decodeFromString<ItemQueryResponse>(body)
        response.items.orEmpty().mapNotNull { dto ->
            val id = dto.id ?: return@mapNotNull null
            val name = dto.name ?: return@mapNotNull null
            JellyfinItem(
                id = id,
                name = name,
                isMovie = dto.type.equals("Movie", ignoreCase = true)
            )
        }
    }

    override suspend fun listEpisodes(
        config: JellyfinConfig,
        seriesId: String
    ): List<JellyfinEpisode> = withContext(Dispatchers.IO) {
        val url = baseUrl(config).newBuilder()
            .addPathSegments("Shows")
            .addPathSegment(seriesId)
            .addPathSegments("Episodes")
            .addQueryParameter("enableImages", "false")
            .addQueryParameter("fields", "MediaSources")
            .build()
        val body = get(config, url)
        val response = json.decodeFromString<ItemQueryResponse>(body)
        response.items.orEmpty().mapNotNull { it.toEpisode() }
    }

    override suspend fun getMovie(
        config: JellyfinConfig,
        itemId: String
    ): JellyfinEpisode? = withContext(Dispatchers.IO) {
        val url = baseUrl(config).newBuilder()
            .addPathSegments("Items")
            .addPathSegment(itemId)
            .addQueryParameter("fields", "MediaSources")
            .build()
        val body = get(config, url)
        runCatching { json.decodeFromString<ItemResponse>(body).toEpisode() }.getOrNull()
    }

    private fun get(config: JellyfinConfig, url: HttpUrl): String {
        val request = Request.Builder()
            .url(url)
            .header("Authorization", config.authHeaders.getValue("Authorization"))
            .header("Accept", "application/json")
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            if (response.code == 401 || response.code == 403) throw JellyfinAuthException()
            if (!response.isSuccessful) throw JellyfinHttpException(response.code, url.encodedPath)
            return response.body?.string()
                ?: throw IOException("Jellyfin returned an empty response for ${url.encodedPath}.")
        }
    }

    private fun baseUrl(config: JellyfinConfig): HttpUrl =
        config.baseUrl?.toHttpUrlOrNull()
            ?: throw IOException("The Jellyfin server address is not a valid http(s) URL.")

    private fun ItemDto.toEpisode(): JellyfinEpisode? {
        val id = id ?: return null
        val source = mediaSources?.firstOrNull()
        val streams = source?.mediaStreams.orEmpty()
        val videoHeight = streams.firstOrNull { it.type.equals("Video", ignoreCase = true) }?.height
        return JellyfinEpisode(
            id = id,
            name = name.orEmpty(),
            indexNumber = indexNumber,
            seasonNumber = parentIndexNumber,
            mediaSourceId = source?.id,
            container = source?.container,
            height = videoHeight ?: source?.height,
            supportsDirectPlay = source?.supportsDirectPlay ?: true
        )
    }

    @Serializable
    private data class ItemQueryResponse(
        @SerialName("Items") val items: List<ItemDto>? = null
    )

    @Serializable
    private data class ItemResponse(
        @SerialName("Id") val id: String? = null,
        @SerialName("Name") val name: String? = null,
        @SerialName("Type") val type: String? = null,
        @SerialName("IndexNumber") val indexNumber: Int? = null,
        @SerialName("ParentIndexNumber") val parentIndexNumber: Int? = null,
        @SerialName("MediaSources") val mediaSources: List<MediaSourceDto>? = null
    ) {
        fun toEpisode(): JellyfinEpisode? {
            val itemId = id ?: return null
            val source = mediaSources?.firstOrNull()
            val videoHeight = source?.mediaStreams.orEmpty()
                .firstOrNull { it.type.equals("Video", ignoreCase = true) }?.height
            return JellyfinEpisode(
                id = itemId,
                name = name.orEmpty(),
                indexNumber = indexNumber ?: 1,
                seasonNumber = parentIndexNumber,
                mediaSourceId = source?.id,
                container = source?.container,
                height = videoHeight ?: source?.height,
                supportsDirectPlay = source?.supportsDirectPlay ?: true
            )
        }
    }

    @Serializable
    private data class ItemDto(
        @SerialName("Id") val id: String? = null,
        @SerialName("Name") val name: String? = null,
        @SerialName("Type") val type: String? = null,
        @SerialName("IndexNumber") val indexNumber: Int? = null,
        @SerialName("ParentIndexNumber") val parentIndexNumber: Int? = null,
        @SerialName("MediaSources") val mediaSources: List<MediaSourceDto>? = null
    )

    @Serializable
    private data class MediaSourceDto(
        @SerialName("Id") val id: String? = null,
        @SerialName("Container") val container: String? = null,
        @SerialName("Height") val height: Int? = null,
        @SerialName("SupportsDirectPlay") val supportsDirectPlay: Boolean? = null,
        @SerialName("MediaStreams") val mediaStreams: List<MediaStreamDto>? = null
    )

    @Serializable
    private data class MediaStreamDto(
        @SerialName("Type") val type: String = "",
        @SerialName("Height") val height: Int? = null
    )
}
