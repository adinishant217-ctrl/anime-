package com.anistream.app.data.local

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.anistream.app.data.local.entity.EpisodeMediaSourceEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class EpisodeMediaSourceTest {

    private lateinit var database: AppDatabase
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `a saved source is found for its episode and can be replaced`() = runTest {
        val dao = database.episodeMediaSourceDao()
        dao.upsert(
            EpisodeMediaSourceEntity(
                animeSlug = "16498",
                episodeNumber = 1,
                url = "https://media.example.test/1.m3u8",
                mimeType = "application/x-mpegURL",
                label = "Your source"
            )
        )

        val stored = dao.find("16498", 1)!!
        assertEquals("https://media.example.test/1.m3u8", stored.url)
        assertNull(dao.find("16498", 2))
        assertEquals(
            setOf(1),
            dao.observeForAnime("16498").first().map { it.episodeNumber }.toSet()
        )

        dao.upsert(
            EpisodeMediaSourceEntity(
                animeSlug = "16498",
                episodeNumber = 1,
                url = "https://media.example.test/1.mp4",
                mimeType = "video/mp4",
                label = "Your source"
            )
        )
        assertEquals(1, dao.observeForAnime("16498").first().size)
        assertEquals("video/mp4", dao.find("16498", 1)!!.mimeType)

        dao.delete("16498", 1)
        assertTrue(dao.observeForAnime("16498").first().isEmpty())
    }

    /**
     * The migration SQL is asserted against a real SQLite database, so a typo in
     * the statement (or a column Room would not accept) fails here rather than on
     * a user's device. The full Room migration runner is not exercised because
     * this schema has never been exported.
     */
    @Test
    fun `migration 1 to 2 creates the media source table with the entity schema`() {
        val file = File(context.cacheDir, "migration-probe.db")
        file.delete()
        val raw = SQLiteDatabase.openOrCreateDatabase(file, null)
        raw.execSQL(AppDatabase.SQL_CREATE_EPISODE_MEDIA_SOURCE)
        raw.execSQL(
            "INSERT INTO episode_media_source " +
                "(animeSlug, episodeNumber, url, mimeType, label, addedAt) " +
                "VALUES ('16498', 3, 'https://media.example.test/3.m3u8', NULL, 'Your source', 5)"
        )
        val cursor = raw.rawQuery(
            "SELECT animeSlug, episodeNumber, url, mimeType, label, addedAt " +
                "FROM episode_media_source",
            null
        )
        assertTrue(cursor.moveToFirst())
        assertEquals("16498", cursor.getString(0))
        assertEquals(3, cursor.getInt(1))
        assertEquals("https://media.example.test/3.m3u8", cursor.getString(2))
        assertTrue(cursor.isNull(3))
        assertEquals("Your source", cursor.getString(4))
        assertEquals(5L, cursor.getLong(5))
        cursor.close()
        raw.close()
        file.delete()
    }
}
