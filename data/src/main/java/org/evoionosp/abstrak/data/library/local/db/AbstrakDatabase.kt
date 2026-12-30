package org.evoionosp.abstrak.data.library.local.db
import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import org.evoionosp.abstrak.data.audiobook.local.dao.AudiobookDao
import org.evoionosp.abstrak.data.audiobook.local.dao.AudiobookDetailDao
import org.evoionosp.abstrak.data.audiobook.local.dao.BookProgressDao
import org.evoionosp.abstrak.data.audiobook.local.dao.PendingProgressDao
import org.evoionosp.abstrak.data.audiobook.local.entity.AudiobookChapterEntity
import org.evoionosp.abstrak.data.audiobook.local.entity.AudiobookDetailEntity
import org.evoionosp.abstrak.data.audiobook.local.entity.AudiobookEntity
import org.evoionosp.abstrak.data.audiobook.local.entity.AudiobookTrackEntity
import org.evoionosp.abstrak.data.audiobook.local.entity.BookProgressEntity
import org.evoionosp.abstrak.data.audiobook.local.entity.PendingProgressEntity
import org.evoionosp.abstrak.data.bookmark.local.BookmarkDao
import org.evoionosp.abstrak.data.bookmark.local.BookmarkEntity
import org.evoionosp.abstrak.data.download.local.dao.TrackDownloadDao
import org.evoionosp.abstrak.data.download.local.entity.TrackDownloadEntity
import org.evoionosp.abstrak.data.library.local.dao.LibraryDao
import org.evoionosp.abstrak.data.library.local.dao.LibrarySyncStateDao
import org.evoionosp.abstrak.data.library.local.entity.LibraryEntity
import org.evoionosp.abstrak.data.library.local.entity.LibrarySyncStateEntity
import org.evoionosp.abstrak.data.stats.local.ListeningSessionDao
import org.evoionosp.abstrak.data.stats.local.ListeningSessionEntity

@Database(
    entities = [
        LibraryEntity::class,
        AudiobookEntity::class,
        AudiobookDetailEntity::class,
        AudiobookChapterEntity::class,
        AudiobookTrackEntity::class,
        BookProgressEntity::class,
        PendingProgressEntity::class,
        LibrarySyncStateEntity::class,
        TrackDownloadEntity::class,
        BookmarkEntity::class,
        ListeningSessionEntity::class,
    ],
    version = 3,
    autoMigrations = [AutoMigration(from = 2, to = 3)],
    exportSchema = true,
)
@TypeConverters(StringListConverters::class)
abstract class AbstrakDatabase : RoomDatabase() {
    abstract fun libraryDao(): LibraryDao

    abstract fun audiobookDao(): AudiobookDao

    abstract fun audiobookDetailDao(): AudiobookDetailDao

    abstract fun bookProgressDao(): BookProgressDao

    abstract fun pendingProgressDao(): PendingProgressDao

    abstract fun librarySyncStateDao(): LibrarySyncStateDao

    abstract fun trackDownloadDao(): TrackDownloadDao

    abstract fun bookmarkDao(): BookmarkDao

    abstract fun listeningSessionDao(): ListeningSessionDao

    internal companion object {
        const val NAME = "abstrak.db"

        val MIGRATIONS: List<Migration> = listOf(Migration1To2)

        /** A missing migration fails the open instead of wiping users' data; only a downgrade starts over. */
        fun build(context: Context): AbstrakDatabase =
            Room
                .databaseBuilder(context, AbstrakDatabase::class.java, NAME)
                .addMigrations(*MIGRATIONS.toTypedArray())
                .fallbackToDestructiveMigrationOnDowngrade(dropAllTables = true)
                .addCallback(InterruptedSyncReset)
                .addCallback(DatabaseResetLog)
                .build()
    }
}
