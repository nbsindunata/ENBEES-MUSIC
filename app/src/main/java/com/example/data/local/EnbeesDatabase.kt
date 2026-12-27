package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        TrackEntity::class,
        PlaylistEntity::class,
        PlaylistTrackCrossRef::class,
        LyricsEntity::class,
        EqPresetEntity::class,
        DailyListeningEntity::class,
        DeletedSongEntity::class
    ],
    version = 6,
    exportSchema = false
)
abstract class EnbeesDatabase : RoomDatabase() {
    abstract fun trackDao(): TrackDao
    abstract fun playlistDao(): PlaylistDao
    abstract fun lyricsDao(): LyricsDao
    abstract fun equalizerDao(): EqualizerDao
    abstract fun dailyListeningDao(): DailyListeningDao
    abstract fun deletedSongDao(): DeletedSongDao

    companion object {
        const val DATABASE_NAME = "enbees_audio.db"

        @Volatile
        private var INSTANCE: EnbeesDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tracks ADD COLUMN hasCustomTags INTEGER NOT NULL DEFAULT 0")
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tracks ADD COLUMN isRemovedByUser INTEGER NOT NULL DEFAULT 0")
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tracks ADD COLUMN canonicalUri TEXT NOT NULL DEFAULT ''")
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS deleted_songs (
                        matchKey TEXT NOT NULL PRIMARY KEY,
                        trackId TEXT NOT NULL DEFAULT '',
                        filePath TEXT NOT NULL DEFAULT '',
                        normalizedTitleArtist TEXT NOT NULL DEFAULT '',
                        deletedAtMs INTEGER NOT NULL DEFAULT 0
                    )
                    """.trimIndent()
                )
            }
        }

        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tracks ADD COLUMN genre TEXT NOT NULL DEFAULT ''")
            }
        }

        fun getInstance(context: Context): EnbeesDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    EnbeesDatabase::class.java,
                    DATABASE_NAME
                )
                    // No destructive fallback: migrations cover 1..6, and a future
                    // missing migration must fail loudly instead of wiping user data.
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
