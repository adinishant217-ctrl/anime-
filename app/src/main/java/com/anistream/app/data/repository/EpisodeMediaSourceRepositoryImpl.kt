package com.anistream.app.data.repository

import com.anistream.app.core.common.ApiException
import com.anistream.app.data.local.dao.EpisodeMediaSourceDao
import com.anistream.app.data.local.entity.EpisodeMediaSourceEntity
import com.anistream.app.domain.model.AuthorizedMediaSource
import com.anistream.app.domain.repository.EpisodeMediaSourceRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class EpisodeMediaSourceRepositoryImpl(
    private val dao: EpisodeMediaSourceDao
) : EpisodeMediaSourceRepository {

    override suspend fun find(animeSlug: String, episodeNumber: Int): AuthorizedMediaSource? =
        dao.find(animeSlug, episodeNumber)?.toDomain()

    override fun observeForAnime(animeSlug: String): Flow<Set<Int>> =
        dao.observeForAnime(animeSlug).map { list -> list.map { it.episodeNumber }.toSet() }

    override suspend fun save(
        animeSlug: String,
        episodeNumber: Int,
        url: String,
        mimeType: String?,
        label: String
    ) {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) {
            dao.delete(animeSlug, episodeNumber)
            return
        }
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
            throw ApiException("A media source must be an http(s) URL.")
        }
        dao.upsert(
            EpisodeMediaSourceEntity(
                animeSlug = animeSlug,
                episodeNumber = episodeNumber,
                url = trimmed,
                mimeType = mimeType,
                label = label
            )
        )
    }

    override suspend fun remove(animeSlug: String, episodeNumber: Int) {
        dao.delete(animeSlug, episodeNumber)
    }

    override suspend fun clear() {
        dao.clear()
    }

    private fun EpisodeMediaSourceEntity.toDomain(): AuthorizedMediaSource = AuthorizedMediaSource(
        animeSlug = animeSlug,
        episodeNumber = episodeNumber,
        url = url,
        mimeType = mimeType,
        label = label
    )
}
