package com.anistream.app.data.remote.anilist

/**
 * The exact GraphQL documents AniStream sends. They are kept in one place so a
 * field change is visible in review and cannot silently drift between calls.
 */
internal object AnilistQueries {

    /** Fields used by both list cards and the detail screen. */
    private const val MEDIA_FIELDS = """
        id
        idMal
        title { romaji english native }
        description(asHtml: false)
        status
        format
        episodes
        duration
        seasonYear
        averageScore
        startDate { year month day }
        coverImage { extraLarge large color }
        bannerImage
        trailer { id site thumbnail }
        genres
        studios(isMain: true) { nodes { name } }
        externalLinks { site url type }
        synonyms
    """

    /**
     * Browse/search over AniList's catalogue.
     *
     * Filter variables are nullable so one document covers every list the app
     * needs: season, status, popularity, score and genre.
     */
    val BROWSE = """
        query Browse(
          ${'$'}page: Int,
          ${'$'}perPage: Int,
          ${'$'}search: String,
          ${'$'}status: MediaStatus,
          ${'$'}season: MediaSeason,
          ${'$'}seasonYear: Int,
          ${'$'}genres: [String],
          ${'$'}sort: [MediaSort]
        ) {
          Page(page: ${'$'}page, perPage: ${'$'}perPage) {
            pageInfo { total currentPage lastPage hasNextPage }
            media(
              type: ANIME,
              search: ${'$'}search,
              status: ${'$'}status,
              season: ${'$'}season,
              seasonYear: ${'$'}seasonYear,
              genre_in: ${'$'}genres,
              sort: ${'$'}sort,
              isAdult: false
            ) {
              $MEDIA_FIELDS
            }
          }
        }
    """.trimIndent()

    val MEDIA = """
        query Media(${'$'}id: Int) {
          Media(id: ${'$'}id, type: ANIME) {
            $MEDIA_FIELDS
          }
        }
    """.trimIndent()

    val AIRING = """
        query Airing(${'$'}page: Int, ${'$'}perPage: Int, ${'$'}from: Int, ${'$'}to: Int) {
          Page(page: ${'$'}page, perPage: ${'$'}perPage) {
            pageInfo { total currentPage lastPage hasNextPage }
            airingSchedules(airingAt_greater: ${'$'}from, airingAt_lesser: ${'$'}to, sort: TIME) {
              airingAt
              episode
              media { $MEDIA_FIELDS }
            }
          }
        }
    """.trimIndent()

    val GENRES = """
        query Genres {
          GenreCollection
        }
    """.trimIndent()
}
