package com.anistream.app.data.local.entity

import androidx.room.Entity

/**
 * A direct HLS/MP4 URL the user supplied for one episode.
 *
 * This is the only thing AniStream will hand to Media3. The URL is entered by
 * the user (their own media, a licensed file, or public-domain sample footage),
 * never extracted from a third-party site.
 */
@Entity(
    tableName = "episode_media_source",
    primaryKeys = ["animeSlug", "episodeNumber"]
)
data class EpisodeMediaSourceEntity(
    val animeSlug: String,
    val episodeNumber: Int,
    val url: String,
    val mimeType: String?,
    val label: String,
    val addedAt: Long = System.currentTimeMillis()
)
