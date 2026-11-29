package com.anistream.app.data.remote.anilist

import okhttp3.RequestBody
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.POST

/**
 * AniList's public GraphQL endpoint.
 *
 * Anivexa declares AniList as its catalogue and identity layer: every Anivexa
 * route is keyed by an AniList id (`/episodes/:anilistId`, `/watch/:provider/
 * :anilistId/...`), and Anivexa itself queries AniList with these same fields to
 * resolve titles and episodes. Anivexa does not expose a search, browse, detail
 * or artwork route, so AniStream reads that catalogue layer directly instead of
 * inventing a passthrough endpoint.
 */
interface AnilistApi {

    @POST("/")
    suspend fun query(@Body body: RequestBody): Response<ResponseBody>
}
