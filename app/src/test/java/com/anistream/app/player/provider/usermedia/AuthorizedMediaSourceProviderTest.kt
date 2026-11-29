package com.anistream.app.player.provider.usermedia

import com.anistream.app.domain.model.AuthorizedMediaSource
import com.anistream.app.domain.repository.EpisodeMediaSourceRepository
import com.anistream.app.player.provider.PlaybackRequest
import com.anistream.app.player.source.PlaybackKind
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthorizedMediaSourceProviderTest {

    private class FakeSources(
        private val stored: AuthorizedMediaSource?
    ) : EpisodeMediaSourceRepository {
        override suspend fun find(animeSlug: String, episodeNumber: Int): AuthorizedMediaSource? = stored
        override fun observeForAnime(animeSlug: String): Flow<Set<Int>> = flowOf(emptySet())
        override suspend fun save(
            animeSlug: String,
            episodeNumber: Int,
            url: String,
            mimeType: String?,
            label: String
        ) = Unit

        override suspend fun remove(animeSlug: String, episodeNumber: Int) = Unit
        override suspend fun clear() = Unit
    }

    private val request = PlaybackRequest(
        animeId = "16498",
        animeTitle = "Attack on Titan",
        episodeNumber = 1,
        episodeTitle = "To You, 2000 Years in the Future"
    )

    private fun source(url: String, mime: String? = null) = AuthorizedMediaSource(
        animeSlug = "16498",
        episodeNumber = 1,
        url = url,
        mimeType = mime,
        label = "Your source"
    )

    @Test
    fun `a saved HLS source becomes a native playback plan`() = runTest {
        val resolution = AuthorizedMediaSourceProvider(
            FakeSources(source("https://media.example.test/16498/1.m3u8"))
        ).resolve(request)!!

        assertEquals(PlaybackKind.NATIVE, resolution.kind)
        assertEquals("https://media.example.test/16498/1.m3u8", resolution.sources.single().url)
        assertEquals("application/x-mpegURL", resolution.sources.single().mimeType)
        assertTrue(resolution.isPlayable)
    }

    @Test
    fun `a saved MP4 source keeps its explicit MIME type`() = runTest {
        val resolution = AuthorizedMediaSourceProvider(
            FakeSources(source("https://media.example.test/clip", mime = "video/mp4"))
        ).resolve(request)!!

        assertEquals("video/mp4", resolution.sources.single().mimeType)
    }

    @Test
    fun `no saved source yields an explicit unavailable reason`() = runTest {
        val resolution = AuthorizedMediaSourceProvider(FakeSources(null)).resolve(request)!!

        assertEquals(PlaybackKind.UNAVAILABLE, resolution.kind)
        assertTrue(resolution.unavailableReason!!.contains("No authorized media source"))
        assertNull(resolution.sources.firstOrNull())
    }

    @Test
    fun `a provider page is refused rather than played`() = runTest {
        val resolution = AuthorizedMediaSourceProvider(
            FakeSources(source("https://anihq.cc/watch/attack-on-titan-episode-1"))
        ).resolve(request)!!

        assertEquals(PlaybackKind.UNAVAILABLE, resolution.kind)
        assertTrue(resolution.unavailableReason!!.contains("does not open provider pages"))
    }

    @Test
    fun `a bare page URL is refused`() = runTest {
        val resolution = AuthorizedMediaSourceProvider(
            FakeSources(source("https://example.com/not-a-video"))
        ).resolve(request)!!

        assertEquals(PlaybackKind.UNAVAILABLE, resolution.kind)
    }
}
