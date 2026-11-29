package com.anistream.app.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.anistream.app.data.local.entity.EpisodeMediaSourceEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface EpisodeMediaSourceDao {

    @Query(
        "SELECT * FROM episode_media_source WHERE animeSlug = :slug AND episodeNumber = :number LIMIT 1"
    )
    suspend fun find(slug: String, number: Int): EpisodeMediaSourceEntity?

    @Query("SELECT * FROM episode_media_source WHERE animeSlug = :slug ORDER BY episodeNumber ASC")
    fun observeForAnime(slug: String): Flow<List<EpisodeMediaSourceEntity>>

    @Upsert
    suspend fun upsert(entity: EpisodeMediaSourceEntity)

    @Query("DELETE FROM episode_media_source WHERE animeSlug = :slug AND episodeNumber = :number")
    suspend fun delete(slug: String, number: Int)

    @Query("DELETE FROM episode_media_source")
    suspend fun clear()
}
