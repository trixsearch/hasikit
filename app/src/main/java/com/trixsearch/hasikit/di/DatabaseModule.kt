package com.trixsearch.hasikit.di

import android.content.Context
import androidx.room.Room
import com.trixsearch.hasikit.data.local.HasikitDatabase
import com.trixsearch.hasikit.data.local.dao.VideoDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): HasikitDatabase {
        return Room.databaseBuilder(
            context,
            HasikitDatabase::class.java,
            "hasikit_db"
        )
            // Migration 1→2: adds favorites, watch_later, watch_history tables
            // Migration 2→3: adds sourceLabel, isStreamable, uploadDate to videos table
            // Migration 3→4: adds fileName/caption + FTS4 videos_fts (local search index)
            // Migration 4→5: adds nullable infoText/infoUrl (channel info-above-file)
            // Migration 5→6: downloads.queuedAt + local_videos table (v1.1.7)
            // Migration 6→7 (v1.1.17 SRT): videos.subtitleFileId/Name/Path
            .addMigrations(
                HasikitDatabase.MIGRATION_1_2,
                HasikitDatabase.MIGRATION_2_3,
                HasikitDatabase.MIGRATION_3_4,
                HasikitDatabase.MIGRATION_4_5,
                HasikitDatabase.MIGRATION_5_6,
                HasikitDatabase.MIGRATION_6_7
            )
            .build()
    }

    @Provides
    fun provideVideoDao(database: HasikitDatabase): VideoDao {
        return database.videoDao()
    }
}
