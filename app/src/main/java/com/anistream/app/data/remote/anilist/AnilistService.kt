package com.anistream.app.data.remote.anilist

import com.anistream.app.core.common.ApiException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody
import retrofit2.Response

/**
 * Thin transport around [AnilistApi]: builds the GraphQL body, checks the HTTP
 * status and the GraphQL `errors` array, and decodes the envelope. Callers deal
 * in [AnilistMedia] and never see a raw response.
 */
class AnilistService(
    private val api: AnilistApi,
    private val json: Json = defaultAnilistJson()
) {

    suspend fun browse(
        page: Int,
        perPage: Int = PAGE_SIZE,
        search: String? = null,
        status: String? = null,
        season: String? = null,
        seasonYear: Int? = null,
        genres: List<String>? = null,
        sort: List<String> = listOf("POPULARITY_DESC")
    ): AnilistBrowseResult {
        val variables = buildJsonObject {
            put("page", page)
            put("perPage", perPage)
            search?.takeIf { it.isNotBlank() }?.let { put("search", it) }
            status?.let { put("status", it) }
            season?.let { put("season", it) }
            seasonYear?.let { put("seasonYear", it) }
            genres?.takeIf { it.isNotEmpty() }?.let { list ->
                putJsonArray("genres") { list.forEach { add(it) } }
            }
            putJsonArray("sort") { sort.forEach { add(it) } }
        }
        val data = execute(AnilistQueries.BROWSE, variables) { it.page }
            ?: throw ApiException("The catalogue returned no results page.")
        return AnilistBrowseResult(
            media = data.media,
            pageInfo = data.pageInfo ?: AnilistPageInfo()
        )
    }

    suspend fun media(anilistId: Int): AnilistMedia {
        val media = execute(AnilistQueries.MEDIA, buildJsonObject { put("id", anilistId) }) { it.media }
        return media ?: throw ApiException("The catalogue has no title with AniList id $anilistId.")
    }

    suspend fun airing(
        fromEpochSeconds: Long,
        toEpochSeconds: Long,
        perPage: Int = AIRING_PAGE_SIZE
    ): List<AnilistAiringSchedule> {
        val data = execute(AnilistQueries.AIRING, buildJsonObject {
            put("page", 1)
            put("perPage", perPage)
            put("from", fromEpochSeconds)
            put("to", toEpochSeconds)
        }) { it.airingSchedule } ?: return emptyList()
        return data.airingSchedules
    }

    suspend fun genres(): List<String> {
        val genres = execute(AnilistQueries.GENRES, buildJsonObject { }) { it.genreCollection }
            ?: return emptyList()
        return genres.filter { it.isNotBlank() }
    }

    private suspend fun <T> execute(
        query: String,
        variables: JsonObject,
        extract: (AnilistData) -> T?
    ): T? = withContext(Dispatchers.IO) {
        val payload = buildJsonObject {
            put("query", query)
            put("variables", variables)
        }
        val response: Response<ResponseBody> = try {
            api.query(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            throw ApiException(
                "Could not reach the AniList catalogue. Check your connection and try again.",
                error
            )
        }

        if (!response.isSuccessful) {
            throw ApiException(anilistHttpMessage(response.code()))
        }
        val raw = response.body()?.string()
        if (raw.isNullOrBlank()) {
            throw ApiException("The catalogue returned an empty response.")
        }
        val envelope = try {
            json.decodeFromString<AnilistEnvelope>(raw)
        } catch (error: Exception) {
            throw ApiException("The catalogue returned data AniStream could not read.", error)
        }
        envelope.errors?.firstOrNull()?.let { graphqlError ->
            throw ApiException(
                "The catalogue rejected the request: " +
                    "${graphqlError.message.ifBlank { "unknown error" }}."
            )
        }
        val data = envelope.data ?: throw ApiException("The catalogue returned no data.")
        extract(data)
    }

    private companion object {
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        const val PAGE_SIZE = 25
        const val AIRING_PAGE_SIZE = 50

        fun anilistHttpMessage(code: Int): String = when (code) {
            429 -> "AniList is rate limiting requests (429). Wait a minute, then retry."
            in 500..599 -> "AniList is unavailable right now ($code). Try again shortly."
            else -> "AniList returned HTTP $code."
        }
    }
}

fun defaultAnilistJson(): Json = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
}

data class AnilistBrowseResult(
    val media: List<AnilistMedia>,
    val pageInfo: AnilistPageInfo
)
