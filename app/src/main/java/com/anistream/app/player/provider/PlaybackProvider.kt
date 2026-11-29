package com.anistream.app.player.provider

import com.anistream.app.domain.model.OfficialLink
import com.anistream.app.player.source.PlaybackKind
import com.anistream.app.player.source.PlaybackResolution
import com.anistream.app.player.source.PlaybackResolver
import com.anistream.app.domain.model.EpisodeDetail

/**
 * Everything a playback provider needs to serve one episode. It is deliberately
 * free of any metadata-provider type: a provider can be an authorized streaming
 * API, an official embed contract, a licensed direct HLS/DASH source or a
 * user-owned media server.
 */
data class PlaybackRequest(
    val animeId: String,
    val animeTitle: String,
    val episodeNumber: Int,
    val episodeTitle: String,
    val episodePageUrl: String? = null,
    val officialLinks: List<OfficialLink> = emptyList()
)

/**
 * Resolves one episode into a playable plan.
 *
 * Implementations must only return sources they are authorized to use. Return
 * `null` when the provider cannot serve the request so the registry can try the
 * next provider. Returning a resolution that is not playable is treated the
 * same as `null`.
 *
 * Adding a provider later (for example a licensed catalogue API or a
 * user-owned media server) means implementing this interface and registering it
 * in the DI container. No screen, ViewModel or metadata code needs to change.
 */
interface PlaybackProvider {
    val id: String
    val displayName: String

    suspend fun resolve(request: PlaybackRequest): PlaybackResolution?
}

/**
 * A source catalogue is the part a provider plugs in: given an episode, return
 * the sources that provider is allowed to publish. Keeping it separate means a
 * new authorized source only supplies data; the shared classification, header
 * and quality ordering logic in [PlaybackResolver] is reused.
 */
interface PlaybackSourceCatalog {
    suspend fun sourcesFor(request: PlaybackRequest): EpisodeDetail?
}

/** Default catalogue: no authorized sources are configured. */
class NoAuthorizedSourcesCatalog : PlaybackSourceCatalog {
    override suspend fun sourcesFor(request: PlaybackRequest): EpisodeDetail? = null
}

/**
 * Turns an authorized source catalogue into a playable resolution using the
 * shared resolver. Direct HLS/DASH/progressive URLs play natively in Media3;
 * an officially supported provider player page is rendered in a WebView.
 */
class CatalogPlaybackProvider(
    private val catalog: PlaybackSourceCatalog,
    private val resolver: PlaybackResolver,
    override val id: String = "catalog",
    override val displayName: String = "Authorized source catalogue"
) : PlaybackProvider {

    override suspend fun resolve(request: PlaybackRequest): PlaybackResolution? {
        val episode = catalog.sourcesFor(request) ?: return null
        val resolution = resolver.resolve(
            episode = episode,
            preferredQuality = null,
            preferHighestQuality = true
        )
        return resolution.takeIf { it.isPlayable }
    }
}

/**
 * Tries every registered provider in order and falls back to an explicit,
 * honest "no authorized source" result. It never invents a stream and never
 * presents a metadata page as if it were a video.
 */
class PlaybackProviderRegistry(
    private val providers: List<PlaybackProvider>
) {

    suspend fun resolve(
        request: PlaybackRequest,
        preferredQuality: String?,
        preferHighestQuality: Boolean
    ): PlaybackResolution {
        // A configured provider that could not serve this episode knows more than
        // the generic message does (wrong library, server offline, missing file),
        // so keep the first explanation it gives.
        var providerReason: String? = null
        for (provider in providers) {
            val resolution = runCatching { provider.resolve(request) }.getOrNull()
            if (resolution != null && resolution.isPlayable) {
                return orderIfNeeded(
                    resolution = resolution,
                    preferredQuality = preferredQuality,
                    preferHighestQuality = preferHighestQuality
                )
            }
            if (providerReason == null && !resolution?.unavailableReason.isNullOrBlank()) {
                providerReason = resolution?.unavailableReason
            }
        }
        val fallback = if (request.officialLinks.isEmpty()) {
            "No authorized playback provider has this episode. AniStream shows metadata " +
                "only and never scrapes or extracts video links."
        } else {
            "No authorized playback provider has this episode. Use the official provider " +
                "links below to watch it where it is licensed."
        }
        return PlaybackResolution(
            kind = PlaybackKind.UNAVAILABLE,
            sources = emptyList(),
            embeddedSources = emptyList(),
            providers = emptyList(),
            headers = emptyMap(),
            unavailableReason = listOfNotNull(providerReason, fallback).distinct().joinToString(" ")
        )
    }

    /**
     * Providers order their own sources. If a caller has a preferred quality we
     * only re-order the already-authorized list, never add a source.
     */
    private fun orderIfNeeded(
        resolution: PlaybackResolution,
        preferredQuality: String?,
        preferHighestQuality: Boolean
    ): PlaybackResolution {
        if (resolution.sources.size < 2 && resolution.embeddedSources.size < 2) {
            return resolution
        }
        val resolver = PlaybackResolver()
        return resolution.copy(
            sources = resolver.orderSources(
                resolution.sources,
                preferredQuality,
                preferHighestQuality
            ),
            embeddedSources = resolver.orderEmbeddedSources(
                resolution.embeddedSources,
                preferredQuality,
                preferHighestQuality
            )
        )
    }

}
