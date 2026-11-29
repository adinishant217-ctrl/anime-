package com.anistream.app.data.remote.anivexa

import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.Url

/**
 * Anivexa's documented routes, as implemented in the upstream `index.js`:
 *
 * - `GET /episodes/:provider[/:provider...]/:anilistId?map=false`
 * - `GET /episodes/:anilistId`
 *
 * The base URL is supplied per call with [Url] because it is user-configurable
 * (Anivexa is self-hosted; it publishes no public deployment).
 *
 * The `/watch/...` and `/stream/...` routes are deliberately not modelled here.
 * They return stream URLs that Anivexa extracts from third-party sites, which is
 * exactly the extraction AniStream does not perform.
 */
interface AnivexaApi {

    @GET
    suspend fun episodesForProviders(
        @Url url: String
    ): Response<ResponseBody>
}
