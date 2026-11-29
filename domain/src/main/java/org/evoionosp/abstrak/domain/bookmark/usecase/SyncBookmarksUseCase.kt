package org.evoionosp.abstrak.domain.bookmark.usecase

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.evoionosp.abstrak.domain.bookmark.repository.BookmarkRepository
import org.evoionosp.abstrak.domain.bookmark.repository.BookmarkSyncResult
import org.evoionosp.abstrak.domain.session.usecase.GetValidSessionUseCase

/**
 * Sends bookmark changes to the server and, with `pull`, reads every bookmark back; one run at a
 * time. A run that ends signed out while a session is still there (a 401 the authenticator couldn't
 * fix for now, or another sign-in meanwhile) is one to try again.
 */
@Singleton
class SyncBookmarksUseCase
    @Inject
    constructor(
        private val repository: BookmarkRepository,
        private val getValidSessionUseCase: GetValidSessionUseCase,
    ) {
        private val mutex = Mutex()

        suspend operator fun invoke(pull: Boolean): BookmarkSyncResult =
            mutex.withLock {
                if (!pull && !repository.hasPendingChanges()) return@withLock BookmarkSyncResult.DONE
                val session = getValidSessionUseCase() ?: return@withLock BookmarkSyncResult.SIGNED_OUT
                when (val result = repository.sync(session.baseUrl, session.accessToken, pull)) {
                    BookmarkSyncResult.SIGNED_OUT -> {
                        if (getValidSessionUseCase() != null) BookmarkSyncResult.RETRY else result
                    }

                    BookmarkSyncResult.DONE, BookmarkSyncResult.RETRY -> {
                        result
                    }
                }
            }
    }
