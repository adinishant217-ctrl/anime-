package com.anistream.app.di

import android.content.Context
import com.anistream.app.data.local.AppDatabase
import com.anistream.app.data.remote.AnimeRemoteDataSource
import com.anistream.app.data.remote.jikan.JikanAnimeRemoteDataSource
import com.anistream.app.data.remote.jikan.JikanApi
import com.anistream.app.data.repository.AnimeRepositoryImpl
import com.anistream.app.data.repository.LibraryRepositoryImpl
import com.anistream.app.data.repository.SettingsRepositoryImpl
import com.anistream.app.domain.repository.AnimeRepository
import com.anistream.app.domain.repository.LibraryRepository
import com.anistream.app.domain.repository.SettingsRepository
import com.anistream.app.feature.websitehub.data.DataStoreWebsiteRepository
import com.anistream.app.feature.websitehub.data.WebsiteRepository
import com.anistream.app.player.engine.Media3PlaybackEngine
import com.anistream.app.player.engine.PlaybackEngine
import com.anistream.app.player.provider.PlaybackProviderRegistry
import com.anistream.app.player.provider.jellyfin.HttpJellyfinApi
import com.anistream.app.player.provider.jellyfin.JellyfinConfig
import com.anistream.app.player.provider.jellyfin.JellyfinPlaybackProvider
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
     * Catalogue/metadata traffic only. Video playback never uses this client;
     * it belongs to the playback engines and providers.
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

    private val jikanApi: JikanApi by lazy {
        Retrofit.Builder()
            .baseUrl(JikanAnimeRemoteDataSource.DEFAULT_BASE_URL)
            .client(metadataClient)
            .build()
            .create(JikanApi::class.java)
    }

    private val remoteDataSource: AnimeRemoteDataSource by lazy {
        JikanAnimeRemoteDataSource(jikanApi)
    }

    val animeRepository: AnimeRepository by lazy { AnimeRepositoryImpl(remoteDataSource) }

    val libraryRepository: LibraryRepository by lazy {
        LibraryRepositoryImpl(database.watchHistoryDao(), database.watchlistDao())
    }

    val settingsRepository: SettingsRepository by lazy { SettingsRepositoryImpl(appContext) }

    /** Saved websites and recent visits for the Website Hub; local to this device. */
    val websiteRepository: WebsiteRepository by lazy { DataStoreWebsiteRepository(appContext) }

    /**
     * Playback is independent from metadata.
     *
     * The bundled provider is Jellyfin: it streams episodes from the user's own
     * (or otherwise authorized) Jellyfin library through Jellyfin's officially
     * documented API, and only when the user configured a server and API key in
     * Settings. No third-party streaming catalogue is scraped, so with no
     * library configured the registry returns an explicit unavailable result and
     * the UI offers the official provider links instead of a fake player.
     *
     * To add another authorized source: implement PlaybackProvider (or supply a
     * PlaybackSourceCatalog to CatalogPlaybackProvider) and append it here.
     */
    val playbackProviders: PlaybackProviderRegistry by lazy {
        PlaybackProviderRegistry(
            listOf(
                JellyfinPlaybackProvider(
                    api = HttpJellyfinApi(),
                    configProvider = {
                        val settings = settingsRepository.settings.first()
                        JellyfinConfig.from(
                            serverUrl = settings.jellyfinServerUrl,
                            apiKey = settings.jellyfinApiKey
                        )
                    }
                )
            )
        )
    }

    fun createPlaybackEngine(): PlaybackEngine = Media3PlaybackEngine(appContext)

    fun createPlaybackResolver(): PlaybackResolver = PlaybackResolver()

    private companion object {
        const val HTTP_CACHE_BYTES = 25L * 1024L * 1024L
    }
}
