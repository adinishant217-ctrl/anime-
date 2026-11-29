package com.anistream.app.data.remote.jikan

import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query

/**
 * Jikan v4 endpoints. The base URL is configurable because the official public
 * API (api.jikan.moe) was discontinued on 1 October 2026; the default is the
 * maintained Jikan-compatible Tenrai deployment. A self-hosted Jikan instance
 * can be used by changing the base URL, with no other code changes.
 */
interface JikanApi {

    @GET("anime")
    suspend fun anime(
        @Query("q") query: String? = null,
        @Query("page") page: Int = 1,
        @Query("limit") limit: Int = 25,
        @Query("type") type: String? = null,
        @Query("status") status: String? = null,
        @Query("genres") genres: String? = null,
        @Query("order_by") orderBy: String? = null,
        @Query("sort") sort: String? = null,
        @Query("sfw") sfw: Boolean? = true
    ): Response<ResponseBody>

    @GET("top/anime")
    suspend fun topAnime(
        @Query("page") page: Int = 1,
        @Query("limit") limit: Int = 25,
        @Query("filter") filter: String? = null,
        @Query("sfw") sfw: Boolean? = true
    ): Response<ResponseBody>

    @GET("seasons/now")
    suspend fun seasonNow(
        @Query("page") page: Int = 1,
        @Query("limit") limit: Int = 25,
        @Query("sfw") sfw: Boolean? = true
    ): Response<ResponseBody>

    @GET("seasons/upcoming")
    suspend fun seasonUpcoming(
        @Query("page") page: Int = 1,
        @Query("limit") limit: Int = 25,
        @Query("sfw") sfw: Boolean? = true
    ): Response<ResponseBody>

    @GET("schedules")
    suspend fun schedules(
        @Query("page") page: Int = 1,
        @Query("limit") limit: Int = 25,
        @Query("sfw") sfw: Boolean? = true
    ): Response<ResponseBody>

    @GET("genres/anime")
    suspend fun animeGenres(): Response<ResponseBody>

    @GET("anime/{id}/full")
    suspend fun animeFull(@Path("id") id: Int): Response<ResponseBody>

    @GET("anime/{id}/episodes")
    suspend fun animeEpisodes(
        @Path("id") id: Int,
        @Query("page") page: Int = 1
    ): Response<ResponseBody>
}
