package com.trixsearch.hasikit.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.trixsearch.hasikit.data.local.dao.VideoDao
import com.trixsearch.hasikit.data.local.entities.DownloadEntity
import com.trixsearch.hasikit.data.local.entities.FavoriteEntity
import com.trixsearch.hasikit.data.local.entities.VideoEntity
import com.trixsearch.hasikit.data.local.entities.VideoFtsEntity
import com.trixsearch.hasikit.data.local.entities.WatchHistoryEntity
import com.trixsearch.hasikit.data.local.entities.WatchLaterEntity
import com.trixsearch.hasikit.data.local.entities.WatchProgressEntity

@Database(
    entities = [
        VideoEntity::class,
        VideoFtsEntity::class,
        WatchProgressEntity::class,
        DownloadEntity::class,
        FavoriteEntity::class,
        WatchLaterEntity::class,
        WatchHistoryEntity::class
    ],
    // Version 4: added fileName/caption columns to videos + FTS4 virtual table videos_fts
    // Version 5: added nullable infoText/infoUrl columns to videos (channel info-above-file)
    version = 5,
    exportSchema = false
)
abstract class HasikitDatabase : RoomDatabase() {
    abstract fun videoDao(): VideoDao

    companion object {
        // Migration 1→2: add favorites, watch_later, watch_history tables
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `favorites` (" +
                        "`videoId` TEXT NOT NULL PRIMARY KEY, " +
                        "`title` TEXT NOT NULL, " +
                        "`thumbnail` TEXT, " +
                        "`source` TEXT NOT NULL, " +
                        "`addedAt` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `watch_later` (" +
                        "`videoId` TEXT NOT NULL PRIMARY KEY, " +
                        "`title` TEXT NOT NULL, " +
                        "`thumbnail` TEXT, " +
                        "`source` TEXT NOT NULL, " +
                        "`addedAt` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `watch_history` (" +
                        "`videoId` TEXT NOT NULL PRIMARY KEY, " +
                        "`title` TEXT NOT NULL, " +
                        "`thumbnail` TEXT, " +
                        "`source` TEXT NOT NULL, " +
                        "`watchedAt` INTEGER NOT NULL)"
                )
            }
        }

        // Migration 2→3: add sourceLabel, isStreamable, uploadDate to videos table
        // These columns enable SQL-level sorting/filtering in VideoDao (Metrolist pattern)
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Add sourceLabel column — default empty string for existing rows
                db.execSQL("ALTER TABLE `videos` ADD COLUMN `sourceLabel` TEXT NOT NULL DEFAULT ''")
                // Add isStreamable column — default true (existing rows are MessageVideo)
                db.execSQL("ALTER TABLE `videos` ADD COLUMN `isStreamable` INTEGER NOT NULL DEFAULT 1")
                // Add uploadDate column — default 0 for existing rows (will be populated on next feed load)
                db.execSQL("ALTER TABLE `videos` ADD COLUMN `uploadDate` INTEGER NOT NULL DEFAULT 0")
            }
        }

        // Migration 3→4: W5 fix — fileName/caption columns + FTS4 virtual table over videos.
        // The FTS table is external-content: its trigger sync set is created below (the same
        // statements Room generates for fresh databases). Existing rows are seeded into the
        // index in one pass. User data is untouched.
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `videos` ADD COLUMN `fileName` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `videos` ADD COLUMN `caption` TEXT NOT NULL DEFAULT ''")
                db.execSQL(
                    "CREATE VIRTUAL TABLE IF NOT EXISTS `videos_fts` USING FTS4(" +
                        "`title` TEXT NOT NULL, `fileName` TEXT NOT NULL, `caption` TEXT NOT NULL, " +
                        "`sourceLabel` TEXT NOT NULL, content=`videos`)"
                )
                // Seed the index with existing rows (FTS4 external content insert by rowid)
                db.execSQL(
                    "INSERT INTO `videos_fts`(docid, `title`, `fileName`, `caption`, `sourceLabel`) " +
                        "SELECT `rowid`, `title`, `fileName`, `caption`, `sourceLabel` FROM `videos`"
                )
                // Sync triggers — byte-identical to the DDL Room generates for fresh
                // databases (verified against HasikitDatabase_Impl): BEFORE_UPDATE deletes
                // the old FTS row, AFTER_UPDATE/AFTER_INSERT re-insert it, BEFORE_DELETE
                // removes it. Existing installs therefore behave exactly like new ones.
                db.execSQL(
                    "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_videos_fts_BEFORE_UPDATE " +
                        "BEFORE UPDATE ON `videos` BEGIN " +
                        "DELETE FROM `videos_fts` WHERE `docid`=OLD.`rowid`; END"
                )
                db.execSQL(
                    "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_videos_fts_BEFORE_DELETE " +
                        "BEFORE DELETE ON `videos` BEGIN " +
                        "DELETE FROM `videos_fts` WHERE `docid`=OLD.`rowid`; END"
                )
                db.execSQL(
                    "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_videos_fts_AFTER_UPDATE " +
                        "AFTER UPDATE ON `videos` BEGIN " +
                        "INSERT INTO `videos_fts`(`docid`, `title`, `fileName`, `caption`, `sourceLabel`) " +
                        "VALUES (NEW.`rowid`, NEW.`title`, NEW.`fileName`, NEW.`caption`, NEW.`sourceLabel`); END"
                )
                db.execSQL(
                    "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_videos_fts_AFTER_INSERT " +
                        "AFTER INSERT ON `videos` BEGIN " +
                        "INSERT INTO `videos_fts`(`docid`, `title`, `fileName`, `caption`, `sourceLabel`) " +
                        "VALUES (NEW.`rowid`, NEW.`title`, NEW.`fileName`, NEW.`caption`, NEW.`sourceLabel`); END"
                )
            }
        }
        // Migration 4→5: v1.1.2 channel info-above-file feature — two nullable columns
        // on `videos` (the info text shown by "View Info" + its first URL). Nullable →
        // no default needed; existing rows read as NULL. FTS table and triggers untouched.
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `videos` ADD COLUMN `infoText` TEXT")
                db.execSQL("ALTER TABLE `videos` ADD COLUMN `infoUrl` TEXT")
            }
        }
    }
}
