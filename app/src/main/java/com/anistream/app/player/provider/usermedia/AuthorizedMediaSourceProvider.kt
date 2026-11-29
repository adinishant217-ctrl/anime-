package com.anistream.app.player.provider.usermedia

import com.anistream.app.domain.repository.EpisodeMediaSourceRepository
import com.anistream.app.player.provider.PlaybackProvider
import com.anistream.app.player.provider.PlaybackRequest
import com.anistream.app.player.source.DirectPlaybackSource
import com.anistream.app.player.source.PlaybackKind
import com.anistream.app.player.source.PlaybackResolution
import com.anistream.app.player.source.PlaybackResolver
import com.anistream.app.player.source.SourceKind

/**
 * The only bundled playback provider.
 *
 * AniStream hands Media3 a URL the user supplied for that exact episode — their
 * own file server, a licensed download, or public-domain sample footage. Nothing
 * is scraped, decrypted or extracted, and a provider embed page is rejected
 * rather than presented as a video.
 */
class AuthorizedMediaSourceProvider(
    private val sources: EpisodeMediaSourceRepository,
    private val resolver: PlaybackResolver = PlaybackResolver()
) : PlaybackProvider {

    override val id: String = "authorized-media"
    override val displayName: String = "Authorized media source"

    override suspend fun resolve(request: PlaybackRequest): PlaybackResolution? {
        val source = sources.find(request.animeId, request.episodeNumber)
            ?: return unavailable(NO_SOURCE_SAVED)

        val mimeType = (source.mimeType ?: PlaybackResolver.mimeTypeFor(source.url))
            ?.takeIf { it in MEDIA_MIME_TYPES }
        val directByExtension = resolver.classify(source.url) == SourceKind.DIRECT_MEDIA
        if (!directByExtension && mimeType == null) {
            return unavailable(UNSUPPORTED_SOURCE)
        }

        return PlaybackResolution(
            kind = PlaybackKind.NATIVE,
            sources = listOf(
                DirectPlaybackSource(
                    url = source.url,
                    qualityLabel = source.label,
                    providerName = displayName,
                    mimeType = mimeType
                )
            ),
            embeddedSources = emptyList(),
            providers = emptyList(),
            headers = emptyMap()
        )
    }

    private fun unavailable(reason: String) = PlaybackResolution(
        kind = PlaybackKind.UNAVAILABLE,
        sources = emptyList(),
        embeddedSources = emptyList(),
        providers = emptyList(),
        headers = emptyMap(),
        unavailableReason = reason
    )

    private companion object {
        /**
         * A URL without a media extension can still be played when the saved
         * record names a media type — signed CDN links often have no suffix.
         * Anything else (HTML, JSON, an embed page) is refused.
         */
        val MEDIA_MIME_TYPES = setOf(
            "application/x-mpegURL",
            "application/vnd.apple.mpegurl",
            "application/dash+xml",
            "video/mp4",
            "video/x-matroska",
            "video/webm",
            "video/quicktime"
        )

        const val NO_SOURCE_SAVED =
            "No authorized media source is saved for this episode. Add an HLS or MP4 address " +
                "you are allowed to play, and AniStream will hand it to the native player."
        const val UNSUPPORTED_SOURCE =
            "The saved address is not a direct HLS, MP4 or DASH file. AniStream does not open " +
                "provider pages or extract video from third-party players."
    }
}
