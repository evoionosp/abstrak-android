package org.evoionosp.abstrak.domain.session.usecase
import java.util.UUID
import javax.inject.Inject
import org.evoionosp.abstrak.domain.audiobook.usecase.SchedulePendingProgressSyncUseCase
import org.evoionosp.abstrak.domain.bookmark.usecase.SchedulePendingBookmarkSyncUseCase
import org.evoionosp.abstrak.domain.session.AccountDataLock
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.session.LogoutStepFailure
import org.evoionosp.abstrak.domain.session.SessionChangeLock
import org.evoionosp.abstrak.domain.session.SessionStore
import org.evoionosp.abstrak.domain.stats.usecase.SchedulePendingListeningSyncUseCase

sealed interface SaveSessionResult {
    data class Saved(
        val session: LoginSession,
    ) : SaveSessionResult

    /** The last account's data couldn't all be removed, so nothing was saved; the failures say why. */
    data class AccountDataNotCleared(
        val failures: List<LogoutStepFailure>,
    ) : SaveSessionResult
}

/**
 * Signing in to another account than the local data's owner clears that data first ([ClearAccountDataUseCase]).
 * If any of it can't be cleared, nothing is saved.
 */
class SaveSessionUseCase
    @Inject
    constructor(
        private val sessionStore: SessionStore,
        private val clearAccountData: ClearAccountDataUseCase,
        private val schedulePendingProgressSync: SchedulePendingProgressSyncUseCase,
        private val schedulePendingBookmarkSync: SchedulePendingBookmarkSyncUseCase,
        private val schedulePendingListeningSync: SchedulePendingListeningSyncUseCase,
        private val sessionChangeLock: SessionChangeLock,
        private val accountDataLock: AccountDataLock,
    ) {
        suspend operator fun invoke(session: LoginSession): SaveSessionResult =
            sessionChangeLock.withLock {
                if (sessionStore.dataOwner() != session.accountKey) {
                    val notCleared = clearAccountData()
                    if (notCleared.isNotEmpty()) return@withLock SaveSessionResult.AccountDataNotCleared(notCleared)
                }
                // every sign-in is its own, even to the same account: work begun under the last one stops there
                val saved =
                    accountDataLock.withLock {
                        sessionStore.saveSession(session.copy(signInId = UUID.randomUUID().toString()))
                    }
                // what waited out an expired session goes now, without a retry's backoff
                schedulePendingProgressSync(immediately = true)
                schedulePendingBookmarkSync(immediately = true)
                schedulePendingListeningSync(immediately = true)
                SaveSessionResult.Saved(saved)
            }
    }
