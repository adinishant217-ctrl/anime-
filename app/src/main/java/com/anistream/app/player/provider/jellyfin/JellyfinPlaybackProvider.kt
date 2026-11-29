package com.anistream.app.player.provider.jellyfin

import com.anistream.app.player.provider.PlaybackProvider
import com.anistream.app.player.provider.PlaybackRequest
import com.anistream.app.player.source.DirectPlaybackSource
import com.anistream.app.player.source.PlaybackKind
import com.anistream.app.player.source.PlaybackResolution
import com.anistream.app.domain.model.StreamProvider
import kotlinx.coroutines.CancellationException
import androidx.media3.common.MimeTypes
import java.io.IOException

/**
 * Plays episodes from a Jellyfin server the user owns or may access.
 *
 * Why this provider is authorized: Jellyfin is a self-hosted, open-source media
 * server with an official, public API (https://api.jellyfin.org) whose purpose
 * is third-party clients. The user supplies the server address and an API key
 * they created, and AniStream only streams files that server already has and
 * exposes to that key. No third-party catalogue is scraped and no provider's
 * DRM, login, geoblocking or anti-bot protection is touched.
 *
 * Direct play is preferred (Jellyfin serves the original file). When the file
 * cannot be direct-played the provider asks Jellyfin's documented HLS endpoint
 * for a transcoded stream, which Media3 plays natively.
 */
class JellyfinPlaybackProvider(
    private val api: JellyfinApi,
    private val configProvider: suspend () -> JellyfinConfig?,
    private val playerUserAgent: String = DEFAULT_USER_AGENT
) : PlaybackProvider {

    override val id: String = "jellyfin"

    override val displayName: String = "Jellyfin library"

    override suspend fun resolve(request: PlaybackRequest): PlaybackResolution? {
        val config = configProvider() ?: return null
        val baseUrl = config.baseUrl ?: return unavailable(
            "The configured Jellyfin server address is not a valid http(s) URL. " +
                "Update it in Settings -> Playback provider."
        )

        val item = try {
            val results = api.searchLibrary(config, request.animeTitle)
            JellyfinMatching.pickSeries(results, request.animeTitle)
                ?: return unavailable(
                    "\"${request.animeTitle}\" is not in your Jellyfin library " +
                        "(no series name matched closely enough)."
                )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            return unavailable(describe(error))
        }

        val episode = try {
            if (item.isMovie) {
                api.getMovie(config, item.id)
            } else {
                JellyfinMatching.pickEpisode(
                    api.listEpisodes(config, item.id),
                    request.episodeNumber
                )
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            return unavailable(describe(error))
        } ?: return unavailable(
            "\"${request.animeTitle}\" exists in your Jellyfin library, but it has no file " +
                "for episode ${request.episodeNumber}."
        )

        val source = buildSource(config, baseUrl, episode)
        return PlaybackResolution(
            kind = PlaybackKind.NATIVE,
            sources = listOf(source),
            embeddedSources = emptyList(),
            providers = listOf(StreamProvider(name = displayName, url = baseUrl)),
            headers = emptyMap(),
            subtitles = emptyList()
        )
    }

    private fun buildSource(
        config: JellyfinConfig,
        baseUrl: String,
        episode: JellyfinEpisode
    ): DirectPlaybackSource {
        val quality = episode.height?.let { "${it}p" } ?: "Auto"
        val headers = config.authHeaders + mapOf("User-Agent" to playerUserAgent)
        val container = episode.container?.lowercase()

        return if (episode.supportsDirectPlay && container in DIRECT_PLAY_CONTAINERS) {
            DirectPlaybackSource(
                url = buildString {
                    append(baseUrl)
                    append("/Videos/")
                    append(episode.id)
                    append("/stream?static=true")
                    episode.mediaSourceId?.let { append("&MediaSourceId=").append(it) }
                },
                qualityLabel = "$quality (direct)",
                providerName = displayName,
                headers = headers,
                mimeType = mimeTypeFor(container)
            )
        } else {
            DirectPlaybackSource(
                url = buildString {
                    append(baseUrl)
                    append("/Videos/")
                    append(episode.id)
                    append("/master.m3u8")
                    episode.mediaSourceId?.let { append("?MediaSourceId=").append(it).append("&") }
                        ?: append("?")
                    append("VideoCodec=h264")
                    append("&AudioCodec=aac,mp3")
                    append("&TranscodingContainer=ts")
                    append("&SegmentContainer=ts")
                    append("&MinSegments=1")
                    append("&BreakOnNonKeyFrames=true")
                },
                qualityLabel = "$quality (HLS)",
                providerName = displayName,
                headers = headers,
                mimeType = MimeTypes.APPLICATION_M3U8
            )
        }
    }

    private fun unavailable(reason: String): PlaybackResolution = PlaybackResolution(
        kind = PlaybackKind.UNAVAILABLE,
        sources = emptyList(),
        embeddedSources = emptyList(),
        providers = emptyList(),
        headers = emptyMap(),
        unavailableReason = reason
    )

    private fun describe(error: Exception): String = when (error) {
        is JellyfinAuthException -> error.message
            ?: "Jellyfin rejected the API key."
        is JellyfinHttpException -> error.message
            ?: "Jellyfin returned an error."
        is IOException -> "Cannot reach the configured Jellyfin server. " +
            "Check that it is online and reachable from this device."
        else -> "Jellyfin could not resolve this episode (${error.javaClass.simpleName})."
    }

    private fun mimeTypeFor(container: String?): String? = when (container) {
        "mkv" -> MimeTypes.VIDEO_MATROSKA
        "webm" -> MimeTypes.VIDEO_WEBM
        "ts" -> "video/mp2t"
        else -> MimeTypes.VIDEO_MP4
    }

    private companion object {
        /** Containers Media3/ExoPlayer can direct-play on Android without remuxing. */
        val DIRECT_PLAY_CONTAINERS = setOf("mp4", "m4v", "mkv", "webm", "mov", "ts")
        const val DEFAULT_USER_AGENT = "AniStream/1.0 (Android)"
    }
}
