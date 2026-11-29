package org.evoionosp.abstrak.data.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import org.evoionosp.abstrak.data.bookmark.repository.BookmarkRepositoryImpl
import org.evoionosp.abstrak.data.bookmark.sync.WorkManagerBookmarkSyncScheduler
import org.evoionosp.abstrak.domain.bookmark.repository.BookmarkRepository
import org.evoionosp.abstrak.domain.bookmark.sync.BookmarkSyncScheduler
import org.evoionosp.abstrak.domain.bookmark.sync.PendingBookmarksFlusher
import org.evoionosp.abstrak.domain.bookmark.usecase.SendPendingBookmarksBeforeSignOut

@Module
@InstallIn(SingletonComponent::class)
abstract class BookmarkModule {
    @Binds
    abstract fun bindBookmarkRepository(impl: BookmarkRepositoryImpl): BookmarkRepository

    @Binds
    abstract fun bindBookmarkSyncScheduler(impl: WorkManagerBookmarkSyncScheduler): BookmarkSyncScheduler

    @Binds
    abstract fun bindPendingBookmarksFlusher(impl: SendPendingBookmarksBeforeSignOut): PendingBookmarksFlusher
}
