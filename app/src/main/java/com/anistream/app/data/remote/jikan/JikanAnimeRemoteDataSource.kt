package com.anistream.app.data.remote.jikan

import com.anistream.app.core.common.ApiException
import com.anistream.app.core.common.EpisodeSlug
import com.anistream.app.data.remote.AnimeRemoteDataSource
import com.anistream.app.data.remote.apiHttpMessage
import com.anistream.app.data.remote.defaultApiJson
import com.anistream.app.domain.model.AnimeDetail
import com.anistream.app.domain.model.EpisodeDetail
import com.anistream.app.domain.model.Genre
import com.anistream.app.domain.model.PagedAnime
import com.anistream.app.domain.model.ScheduleDay
import com.anistream.app.domain.model.SearchResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import okhttp3.ResponseBody
import retrofit2.Response
import java.util.concurrent.ConcurrentHashMap

/**
 * Jikan v4 metadata provider.
 *
 * The Jikan public API (api.jikan.moe) was discontinued on 1 October 2026. This
 * client therefore speaks the same schema against a maintained deployment
 * (Tenrai by default) and accepts any self-hosted Jikan base URL. It only reads
 * catalogue, artwork and episode metadata. It never asks for, derives or
 * extracts a video URL: playback is handled by separate PlaybackProvider
 * implementations.
 */
class JikanAnimeRemoteDataSource(
    private val api: JikanApi,
    private val json: Json = defaultApiJson(),
    private val clock: () -> Long = System::currentTimeMillis,
    private val pause: suspend (Long) -> Unit = { delay(it) }
) : AnimeRemoteDataSource {

    private data class CacheEntry(
        val value: Any?,
        val expiresAt: Long
    )

    private val cache = ConcurrentHashMap<String, CacheEntry>()
    private val throttleMutex = Mutex()
    private var lastRequestAt = 0L

    // ---------------------------------------------------------------- catalogue

    override suspend fun fetchOngoing(page: Int): Result<PagedAnime> = paged(
        key = "season-now:$page",
        ttl = LIST_TTL_MS,
        page = page
    ) { api.seasonNow(page = page, limit = PAGE_SIZE) }

    override suspend fun fetchCompleted(page: Int): Result<PagedAnime> = paged(
        key = "completed:$page",
        ttl = LIST_TTL_MS,
        page = page
    ) {
        api.anime(
            page = page,
            limit = PAGE_SIZE,
            status = "complete",
            orderBy = "score",
            sort = "desc"
        )
    }

    override suspend fun fetchPopular(page: Int): Result<PagedAnime> = paged(
        key = "popular:$page",
        ttl = LIST_TTL_MS,
        page = page
    ) { api.topAnime(page = page, limit = PAGE_SIZE) }

    override suspend fun fetchUpcoming(page: Int): Result<PagedAnime> = paged(
        key = "upcoming:$page",
        ttl = LIST_TTL_MS,
        page = page
    ) { api.seasonUpcoming(page = page, limit = PAGE_SIZE) }

    override suspend fun fetchGenres(): Result<List<Genre>> = cached(
        key = "genres",
        ttl = GENRE_TTL_MS
    ) {
        request({ api.animeGenres() }) { body ->
            val envelope = decode<JikanEnvelope<List<JikanNamedEntity>>>(body)
            envelope.data.orEmpty()
                .filter { it.mal_id != null && it.name.isNotBlank() }
                .map { it.toGenre() }
        }
    }

    override suspend fun fetchGenreAnime(slug: String, page: Int): Result<PagedAnime> = paged(
        key = "genre:$slug:$page",
        ttl = LIST_TTL_MS,
        page = page
    ) {
        api.anime(
            page = page,
            limit = PAGE_SIZE,
            genres = slug,
            orderBy = "popularity",
            sort = "asc"
        )
    }

    override suspend fun search(query: String): Result<SearchResult> = cached(
        key = "search:${query.trim().lowercase()}",
        ttl = SEARCH_TTL_MS
    ) {
        request({
            api.anime(
                query = query.trim(),
                page = 1,
                limit = SEARCH_PAGE_SIZE,
                orderBy = "members",
                sort = "desc"
            )
        }) { body ->
            val envelope = decode<JikanEnvelope<List<JikanAnime>>>(body)
            val items = envelope.data.orEmpty().map { it.toSummary() }
            SearchResult(
                query = query,
                total = envelope.pagination?.items?.total ?: items.size,
                items = items
            )
        }
    }

    /**
     * The provider publishes a rolling weekly schedule. All pages are merged and
     * grouped by broadcast day so the home and explore screens can show a real
     * airing calendar instead of a single season snapshot.
     */
    override suspend fun fetchSchedule(): Result<List<ScheduleDay>> = cached(
        key = "schedule",
        ttl = SCHEDULE_TTL_MS
    ) {
        val all = mutableListOf<JikanAnime>()
        var page = 1
        var hasNext = true
        while (hasNext && page <= MAX_SCHEDULE_PAGES) {
            val result = request({ api.schedules(page = page, limit = PAGE_SIZE) }) { body ->
                val envelope = decode<JikanEnvelope<List<JikanAnime>>>(body)
                envelope.data.orEmpty() to (envelope.pagination?.has_next_page == true)
            }
            val (items, next) = result.getOrThrow()
            all += items.filter { it.mal_id > 0 }
            hasNext = next
            page++
        }
        Result.success(all.distinctBy { it.mal_id }.toScheduleDays())
    }

    // ------------------------------------------------------------------ details

    override suspend fun fetchAnimeDetail(slug: String): Result<AnimeDetail> {
        val animeId = slug.trim().toIntOrNull()
            ?: EpisodeSlug.animeId(slug)?.toIntOrNull()
            ?: return Result.failure(
                ApiException("That title identifier is not a valid catalogue id.")
            )
        return cached(key = "detail:$animeId", ttl = DETAIL_TTL_MS) {
            val anime = request({ api.animeFull(animeId) }) { body ->
                decode<JikanEnvelope<JikanAnime>>(body).data
                    ?: throw ApiException("The metadata provider returned no title data.")
            }.getOrThrow()

            val episodes = mutableListOf<com.anistream.app.domain.model.Episode>()
            var page = 1
            var hasNext = true
            while (hasNext && page <= MAX_EPISODE_PAGES) {
                val pageResult = request({
                    api.animeEpisodes(id = animeId, page = page)
                }) { body ->
                    val envelope = decode<JikanEnvelope<List<JikanEpisode>>>(body)
                    envelope.data.orEmpty() to (envelope.pagination?.has_next_page == true)
                }.getOrThrow()
                val (items, next) = pageResult
                val offset = episodes.size
                episodes += items.mapIndexed { index, dto ->
                    dto.toDomain(animeId, fallbackNumber = offset + index + 1)
                }
                hasNext = next
                page++
            }

            val complete = !hasNext
            val ordered = episodes.distinctBy { it.number }.sortedBy { it.number }
            val withMovie = if (ordered.isEmpty() && anime.type.equals("Movie", true)) {
                listOf(
                    com.anistream.app.domain.model.Episode(
                        slug = EpisodeSlug.encode(animeId.toString(), 1),
                        title = anime.listTitle,
                        number = 1,
                        date = anime.aired?.from?.take(10),
                        url = anime.url,
                        displayTitle = "Full feature",
                        thumbnailUrl = anime.posterUrl
                    )
                )
            } else {
                ordered
            }
            Result.success(
                anime.toDetail(episodes = withMovie, episodesComplete = complete)
            )
        }
    }

    /**
     * Kept for callers that already hold an episode slug. Jikan only publishes
     * episode metadata, so the returned record intentionally has no stream
     * sources; an authorized PlaybackProvider is what decides playability.
     */
    override suspend fun fetchEpisode(slug: String): Result<EpisodeDetail> {
        val animeId = EpisodeSlug.animeId(slug) ?: return Result.failure(
            ApiException("That episode identifier is not valid.")
        )
        val number = EpisodeSlug.number(slug) ?: return Result.failure(
            ApiException("That episode identifier is not valid.")
        )
        return fetchAnimeDetail(animeId).mapCatching { detail ->
            val index = detail.episodes.indexOfFirst { it.number == number }
            val episode = detail.episodes.getOrNull(index)
                ?: throw ApiException("The metadata provider does not list that episode.")
            EpisodeDetail(
                slug = slug,
                title = episode.title,
                url = episode.url,
                releaseTime = episode.date,
                previousEpisodeSlug = detail.episodes.getOrNull(index - 1)?.slug,
                nextEpisodeSlug = detail.episodes.getOrNull(index + 1)?.slug,
                defaultStreamUrl = null,
                qualities = emptyList()
            )
        }
    }

    // ---------------------------------------------------------------- internals

    private suspend fun paged(
        key: String,
        ttl: Long,
        page: Int,
        call: suspend () -> Response<ResponseBody>
    ): Result<PagedAnime> = cached(key = key, ttl = ttl) {
        request(call) { body ->
            val envelope = decode<JikanEnvelope<List<JikanAnime>>>(body)
            val items = envelope.data.orEmpty().map { it.toSummary() }
            PagedAnime(
                items = items,
                page = envelope.pagination?.current_page?.takeIf { it > 0 } ?: page,
                hasNext = envelope.pagination?.has_next_page == true
            )
        }
    }

    private suspend fun <T : Any> cached(
        key: String,
        ttl: Long,
        load: suspend () -> Result<T>
    ): Result<T> {
        val hit = cache[key]
        if (hit != null && hit.expiresAt > clock()) {
            @Suppress("UNCHECKED_CAST")
            return Result.success(hit.value as T)
        }
        val result = try {
            load()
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

    private suspend fun <T> request(
        call: suspend () -> Response<ResponseBody>,
        decode: (String) -> T
    ): Result<T> = withContext(Dispatchers.IO) {
        try {
            var lastCode = -1
            for (attempt in 0..1) {
                throttle()
                val response = call()
                if (response.isSuccessful) {
                    val body = response.body()?.string()
                    if (body.isNullOrBlank()) {
                        return@withContext Result.failure(ApiException(EMPTY_RESPONSE))
                    }
                    return@withContext Result.success(decode(body))
                }
                lastCode = response.code()
                if (lastCode != 429 || attempt == 1) {
                    return@withContext Result.failure(ApiException(apiHttpMessage(lastCode)))
                }
                val retryAfter = response.headers()["Retry-After"]
                    ?.toLongOrNull()
                    ?.times(1_000L)
                    ?: RATE_LIMIT_BACKOFF_MS
                pause(retryAfter.coerceIn(500L, 5_000L))
            }
            Result.failure(ApiException(apiHttpMessage(lastCode)))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    /** Tenrai allows 4 requests/second; keep a margin so bursts never 429. */
    private suspend fun throttle() {
        throttleMutex.withLock {
            val sinceLast = clock() - lastRequestAt
            if (sinceLast in 0 until MIN_REQUEST_INTERVAL_MS) {
                pause(MIN_REQUEST_INTERVAL_MS - sinceLast)
            }
            lastRequestAt = clock()
        }
    }

    private inline fun <reified T> decode(body: String): T = json.decodeFromString(body)

    companion object {
        /** Maintained Jikan v4-compatible deployment. */
        const val DEFAULT_BASE_URL = "https://api.tenrai.org/v1/"

        const val PAGE_SIZE = 25
        const val SEARCH_PAGE_SIZE = 24

        private const val LIST_TTL_MS = 5 * 60 * 1000L
        private const val SEARCH_TTL_MS = 5 * 60 * 1000L
        private const val DETAIL_TTL_MS = 30 * 60 * 1000L
        private const val SCHEDULE_TTL_MS = 30 * 60 * 1000L
        private const val GENRE_TTL_MS = 24 * 60 * 60 * 1000L

        private const val MAX_EPISODE_PAGES = 5
        private const val MAX_SCHEDULE_PAGES = 8
        private const val MAX_CACHE_ENTRIES = 256
        private const val MIN_REQUEST_INTERVAL_MS = 280L
        private const val RATE_LIMIT_BACKOFF_MS = 1_500L
        private const val EMPTY_RESPONSE = "The metadata provider returned an empty response."
    }
}
