package com.anistream.app.di

import android.content.Context
import com.anistream.app.data.local.AppDatabase
import com.anistream.app.data.remote.AnimeRemoteDataSource
import com.anistream.app.data.remote.AnivexaAnimeRemoteDataSource
import com.anistream.app.data.remote.anilist.AnilistApi
import com.anistream.app.data.remote.anilist.AnilistService
import com.anistream.app.data.remote.anivexa.AnivexaApi
import com.anistream.app.data.repository.AnimeRepositoryImpl
import com.anistream.app.data.repository.EpisodeMediaSourceRepositoryImpl
import com.anistream.app.data.repository.LibraryRepositoryImpl
import com.anistream.app.data.repository.SettingsRepositoryImpl
import com.anistream.app.domain.repository.AnimeRepository
import com.anistream.app.domain.repository.EpisodeMediaSourceRepository
import com.anistream.app.domain.repository.LibraryRepository
import com.anistream.app.domain.repository.SettingsRepository
import com.anistream.app.player.engine.Media3PlaybackEngine
import com.anistream.app.player.engine.PlaybackEngine
import com.anistream.app.player.provider.PlaybackProviderRegistry
import com.anistream.app.player.provider.usermedia.AuthorizedMediaSourceProvider
import com.anistream.app.player.source.PlaybackResolver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import okhttp3.Cache
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import java.io.File
import java.util.concurrent.TimeUnit

class AppContainer(context: Context) {

    private val appContext = context.applicationContext

    /** Used for progress writes that must finish after a ViewModel is cleared. */
    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val database: AppDatabase by lazy { AppDatabase.build(appContext) }

    /**
     * Catalogue and episode-list traffic only. Video playback never uses this
     * client; it belongs to the playback engines and providers.
     */
    private val metadataClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(35, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .callTimeout(50, TimeUnit.SECONDS)
            .cache(Cache(File(appContext.cacheDir, "anistream_metadata_http"), HTTP_CACHE_BYTES))
            .addInterceptor { chain ->
                val request = chain.request().newBuilder()
                    .header("Accept", "application/json")
                    .header("User-Agent", "AniStream/1.0 (Android)")
                    .build()
                chain.proceed(request)
            }
            .build()
    }

    private val anilistApi: AnilistApi by lazy {
        Retrofit.Builder()
            .baseUrl(ANILIST_BASE_URL)
            .client(metadataClient)
            .build()
            .create(AnilistApi::class.java)
    }

    /**
     * Anivexa calls pass an absolute URL per request, because the deployment
     * address is a user setting rather than a fixed host.
     */
    private val anivexaApi: AnivexaApi by lazy {
        Retrofit.Builder()
            .baseUrl("http://localhost/")
            .client(metadataClient)
            .build()
            .create(AnivexaApi::class.java)
    }

    val settingsRepository: SettingsRepository by lazy { SettingsRepositoryImpl(appContext) }

    private val remoteDataSource: AnimeRemoteDataSource by lazy {
        AnivexaAnimeRemoteDataSource(
            anilist = AnilistService(anilistApi),
            anivexa = anivexaApi,
            baseUrlProvider = { settingsRepository.settings.first().anivexaBaseUrl }
        )
    }

    val animeRepository: AnimeRepository by lazy { AnimeRepositoryImpl(remoteDataSource) }

    val libraryRepository: LibraryRepository by lazy {
        LibraryRepositoryImpl(database.watchHistoryDao(), database.watchlistDao())
    }

    val episodeMediaSourceRepository: EpisodeMediaSourceRepository by lazy {
        EpisodeMediaSourceRepositoryImpl(database.episodeMediaSourceDao())
    }

    /**
     * Playback is independent from the catalogue.
     *
     * The only bundled provider serves direct HLS/MP4/DASH URLs the user saved
     * for an episode — their own media or a licensed/public-domain source.
     * Anivexa's `/watch` routes are not wired in: they return streams that
     * Anivexa extracts from third-party sites, including AES-wrapped manifests
     * and obfuscated segments, which AniStream does not decrypt or unwrap.
     *
     * With no source saved, the registry returns an explicit unavailable result
     * and the UI offers the official streaming links instead of a fake player.
     */
    val playbackProviders: PlaybackProviderRegistry by lazy {
        PlaybackProviderRegistry(
            listOf(
                AuthorizedMediaSourceProvider(
                    sources = episodeMediaSourceRepository,
                    resolver = PlaybackResolver()
                )
            )
        )
    }

    fun createPlaybackEngine(): PlaybackEngine = Media3PlaybackEngine(appContext)

    fun createPlaybackResolver(): PlaybackResolver = PlaybackResolver()

    private companion object {
        const val ANILIST_BASE_URL = "https://graphql.anilist.co/"
        const val HTTP_CACHE_BYTES = 25L * 1024L * 1024L
    }
}
