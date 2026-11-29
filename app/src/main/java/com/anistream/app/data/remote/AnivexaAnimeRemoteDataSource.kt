package com.anistream.app.data.remote

import com.anistream.app.core.common.ApiException
import com.anistream.app.core.common.EpisodeSlug
import com.anistream.app.data.remote.anilist.AnilistService
import com.anistream.app.data.remote.anilist.toDetail
import com.anistream.app.data.remote.anilist.toScheduleDays
import com.anistream.app.data.remote.anilist.toSummary
import com.anistream.app.data.remote.anivexa.AnivexaApi
import com.anistream.app.data.remote.anivexa.AnivexaConfig
import com.anistream.app.data.remote.anivexa.AnivexaEpisodeParser
import com.anistream.app.data.remote.anivexa.toDomainEpisodes
import com.anistream.app.domain.model.AnimeDetail
import com.anistream.app.domain.model.Episode
import com.anistream.app.domain.model.Genre
import com.anistream.app.domain.model.PagedAnime
import com.anistream.app.domain.model.ScheduleDay
import com.anistream.app.domain.model.SearchResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import retrofit2.Response
import okhttp3.ResponseBody
import java.util.concurrent.ConcurrentHashMap

/**
 * The app's single external anime integration.
 *
 * Catalogue, artwork and schedule come from AniList, because Anivexa declares
 * AniList its catalogue and identity layer and exposes no read route for them
 * (see docs/ANIVEXA_MIGRATION.md). Episode lists come from Anivexa itself,
 * keyed by AniList id. Anime identity in AniStream is the AniList id, so no MAL
 * or other mapping is needed and an unmatched title never resolves to a
 * different season: Anivexa verifies each match against the AniList id it was
 * given, and a payload whose episode ids name another id is discarded.
 *
 * This class never asks for, derives or extracts a video URL.
 */
class AnivexaAnimeRemoteDataSource(
    private val anilist: AnilistService,
    private val anivexa: AnivexaApi,
    private val baseUrlProvider: suspend () -> String,
    private val clock: () -> Long = System::currentTimeMillis
) : AnimeRemoteDataSource {

    private data class CacheEntry(val value: Any?, val expiresAt: Long)

    private val cache = ConcurrentHashMap<String, CacheEntry>()

    // ---------------------------------------------------------------- catalogue

    override suspend fun fetchOngoing(page: Int): Result<PagedAnime> = paged(
        key = "ongoing:$page",
        page = page
    ) {
        anilist.browse(page = page, status = "RELEASING", sort = listOf("POPULARITY_DESC"))
    }

    override suspend fun fetchCompleted(page: Int): Result<PagedAnime> = paged(
        key = "completed:$page",
        page = page
    ) {
        anilist.browse(page = page, status = "FINISHED", sort = listOf("SCORE_DESC"))
    }

    override suspend fun fetchPopular(page: Int): Result<PagedAnime> = paged(
        key = "popular:$page",
        page = page
    ) {
        anilist.browse(page = page, sort = listOf("POPULARITY_DESC"))
    }

    override suspend fun fetchUpcoming(page: Int): Result<PagedAnime> = paged(
        key = "upcoming:$page",
        page = page
    ) {
        anilist.browse(page = page, status = "NOT_YET_RELEASED", sort = listOf("POPULARITY_DESC"))
    }

    override suspend fun fetchGenres(): Result<List<Genre>> = cached(
        key = "genres",
        ttl = GENRE_TTL_MS
    ) {
        anilist.genres().map { Genre(name = it, slug = it) }
    }

    override suspend fun fetchGenreAnime(slug: String, page: Int): Result<PagedAnime> = paged(
        key = "genre:$slug:$page",
        page = page
    ) {
        anilist.browse(
            page = page,
            genres = listOf(slug),
            sort = listOf("POPULARITY_DESC")
        )
    }

    override suspend fun search(query: String): Result<SearchResult> = cached(
        key = "search:${query.trim().lowercase()}",
        ttl = LIST_TTL_MS
    ) {
        val result = anilist.browse(
            page = 1,
            perPage = SEARCH_PAGE_SIZE,
            search = query.trim(),
            sort = listOf("SEARCH_MATCH")
        )
        SearchResult(
            query = query,
            total = result.pageInfo.total,
            items = result.media.filter { it.id > 0 }.map { it.toSummary() }
        )
    }

    /**
     * A rolling week of AniList airing schedules, grouped into the app's
     * weekday buckets. AniList exposes the broadcast timestamp, not a weekday
     * string, so the grouping is computed in the device's time zone.
     */
    override suspend fun fetchSchedule(): Result<List<ScheduleDay>> = cached(
        key = "schedule",
        ttl = SCHEDULE_TTL_MS
    ) {
        val nowSeconds = clock() / 1_000L
        val weekSeconds = 7L * 24L * 60L * 60L
        val schedules = anilist.airing(
            fromEpochSeconds = nowSeconds,
            toEpochSeconds = nowSeconds + weekSeconds
        )
        val days = schedules.toScheduleDays()
        if (days.isEmpty()) {
            throw ApiException("The catalogue has no airing schedule for the coming week.")
        }
        days
    }

    // ------------------------------------------------------------------ details

    override suspend fun fetchAnimeDetail(slug: String): Result<AnimeDetail> {
        val animeId = slug.trim().toIntOrNull()
            ?: EpisodeSlug.animeId(slug)?.toIntOrNull()
            ?: return Result.failure(
                ApiException("That title identifier is not a valid AniList id.")
            )
        return cached(key = "detail:$animeId", ttl = DETAIL_TTL_MS) {
            val media = anilist.media(animeId)
            val episodeList = fetchEpisodes(animeId)
            val episodes = episodeList.episodes.ifEmpty {
                // A film has no episode list upstream; give the player a single
                // "full feature" entry so an authorized source can still be
                // attached to it.
                if (media.format.equals("MOVIE", ignoreCase = true)) {
                    listOf(
                        Episode(
                            slug = EpisodeSlug.encode(animeId.toString(), 1),
                            title = media.title?.let { it.romaji ?: it.english } ?: "Full feature",
                            number = 1,
                            displayTitle = "Full feature",
                            url = null,
                            thumbnailUrl = media.coverImage?.large
                        )
                    )
                } else {
                    emptyList()
                }
            }
            media.toDetail(
                episodes = episodes,
                episodesComplete = episodeList.complete,
                episodeSource = episodeList.provider
            )
        }
    }

    private data class EpisodeResult(
        val episodes: List<com.anistream.app.domain.model.Episode>,
        val provider: String?,
        val complete: Boolean
    )

    /**
     * Episode lists come from Anivexa only. A provider failure is not a detail
     * failure: the title still renders with its artwork and metadata and the UI
     * says no episodes are listed, instead of inventing entries.
     */
    private suspend fun fetchEpisodes(anilistId: Int): EpisodeResult {
        val baseUrl = runCatching { baseUrlProvider() }.getOrDefault("")
        if (AnivexaConfig.normalizeBaseUrl(baseUrl) == null) {
            return EpisodeResult(emptyList(), null, complete = true)
        }

        val primary = requestEpisodes(baseUrl, anilistId, AnivexaConfig.PRIMARY_PROVIDERS)
        val primarySelected = AnivexaEpisodeParser.selectPrimary(primary)
        if (primarySelected != null) {
            return EpisodeResult(
                episodes = primarySelected.toDomainEpisodes(anilistId),
                provider = primarySelected.provider,
                complete = true
            )
        }

        val fallback = requestEpisodes(baseUrl, anilistId, AnivexaConfig.FALLBACK_PROVIDERS)
        val fallbackSelected = AnivexaEpisodeParser.selectPrimary(fallback)
        if (fallbackSelected != null) {
            return EpisodeResult(
                episodes = fallbackSelected.toDomainEpisodes(anilistId),
                provider = fallbackSelected.provider,
                complete = true
            )
        }
        return EpisodeResult(emptyList(), null, complete = true)
    }

    private suspend fun requestEpisodes(
        baseUrl: String,
        anilistId: Int,
        providers: List<String>
    ): List<com.anistream.app.data.remote.anivexa.AnivexaProviderEpisodes> {
        val url = runCatching {
            AnivexaConfig.episodesUrl(baseUrl, providers, anilistId)
        }.getOrNull() ?: return emptyList()
        return withContext(Dispatchers.IO) {
            try {
                val response: Response<ResponseBody> = anivexa.episodesForProviders(url)
                if (!response.isSuccessful) return@withContext emptyList()
                val body = response.body()?.string().orEmpty()
                if (body.isBlank()) return@withContext emptyList()
                AnivexaEpisodeParser.parse(body, anilistId, providers)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                emptyList()
            }
        }
    }

    // ---------------------------------------------------------------- internals

    private suspend fun paged(
        key: String,
        page: Int,
        load: suspend () -> com.anistream.app.data.remote.anilist.AnilistBrowseResult
    ): Result<PagedAnime> = cached(key = key, ttl = LIST_TTL_MS) {
        val result = load()
        PagedAnime(
            items = result.media.filter { it.id > 0 }.map { it.toSummary() },
            page = result.pageInfo.currentPage.takeIf { it > 0 } ?: page,
            hasNext = result.pageInfo.hasNextPage
        )
    }

    private suspend fun <T : Any> cached(
        key: String,
        ttl: Long,
        load: suspend () -> T
    ): Result<T> {
        val hit = cache[key]
        if (hit != null && hit.expiresAt > clock()) {
            @Suppress("UNCHECKED_CAST")
            return Result.success(hit.value as T)
        }
        val result = try {
            Result.success(load())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        }
        result.getOrNull()?.let { value ->
            if (cache.size > MAX_CACHE_ENTRIES) cache.clear()
            cache[key] = CacheEntry(value, clock() + ttl)
        }
        return result
    }

    private companion object {
        const val LIST_TTL_MS = 5 * 60 * 1000L
        const val DETAIL_TTL_MS = 30 * 60 * 1000L
        const val SCHEDULE_TTL_MS = 30 * 60 * 1000L
        const val GENRE_TTL_MS = 24 * 60 * 60 * 1000L
        const val MAX_CACHE_ENTRIES = 256
        const val SEARCH_PAGE_SIZE = 24
    }
}
