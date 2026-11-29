package com.anistream.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.anistream.app.data.local.dao.EpisodeMediaSourceDao
import com.anistream.app.data.local.dao.WatchHistoryDao
import com.anistream.app.data.local.dao.WatchlistDao
import com.anistream.app.data.local.entity.EpisodeMediaSourceEntity
import com.anistream.app.data.local.entity.WatchHistoryEntity
import com.anistream.app.data.local.entity.WatchlistEntity

@Database(
    entities = [
        WatchHistoryEntity::class,
        WatchlistEntity::class,
        EpisodeMediaSourceEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun watchHistoryDao(): WatchHistoryDao
    abstract fun watchlistDao(): WatchlistDao
    abstract fun episodeMediaSourceDao(): EpisodeMediaSourceDao

    companion object {

        /**
         * v2 only adds the `episode_media_source` table. Watch history,
         * watchlist and settings are untouched, so an existing install keeps its
         * data instead of being wiped by a destructive fallback.
         */
        internal const val SQL_CREATE_EPISODE_MEDIA_SOURCE =
            "CREATE TABLE IF NOT EXISTS `episode_media_source` (" +
                "`animeSlug` TEXT NOT NULL, " +
                "`episodeNumber` INTEGER NOT NULL, " +
                "`url` TEXT NOT NULL, " +
                "`mimeType` TEXT, " +
                "`label` TEXT NOT NULL, " +
                "`addedAt` INTEGER NOT NULL, " +
                "PRIMARY KEY(`animeSlug`, `episodeNumber`))"

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(SQL_CREATE_EPISODE_MEDIA_SOURCE)
            }
        }

        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "anistream.db")
                .addMigrations(MIGRATION_1_2)
                .build()
    }
}
