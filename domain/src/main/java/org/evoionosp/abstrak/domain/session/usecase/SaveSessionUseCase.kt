package org.evoionosp.abstrak.domain.session.usecase
import java.util.UUID
import javax.inject.Inject
import org.evoionosp.abstrak.domain.audiobook.usecase.SchedulePendingProgressSyncUseCase
import org.evoionosp.abstrak.domain.bookmark.usecase.SchedulePendingBookmarkSyncUseCase
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.session.SessionStore

/**
 * Saves the session a sign-in made. Signing in to a different account than the one the local data
 * belongs to removes that data first ([ClearAccountDataUseCase]): its books, downloads, and the
 * progress and bookmarks not yet sent, which would otherwise go to the new account's server as if
 * they were its own. If any of it can't be removed, the sign-in installs nothing and returns null,
 * so the new account never opens over the last one's data; signing in again tries the removal again.
 * The same account signing back in after its session expired keeps everything, and the changes it
 * kept meanwhile are sent at once.
 */
class SaveSessionUseCase
    @Inject
    constructor(
        private val sessionStore: SessionStore,
        private val clearAccountData: ClearAccountDataUseCase,
        private val schedulePendingProgressSync: SchedulePendingProgressSyncUseCase,
        private val schedulePendingBookmarkSync: SchedulePendingBookmarkSyncUseCase,
    ) {
        suspend operator fun invoke(session: LoginSession): LoginSession? {
            if (sessionStore.dataOwner() != session.accountKey && clearAccountData().isNotEmpty()) return null
            // every sign-in is its own, even to the same account: work begun under the last one stops there
            val saved = sessionStore.saveSession(session.copy(signInId = UUID.randomUUID().toString()))
            // what waited out an expired session goes now, without a retry's backoff
            schedulePendingProgressSync(immediately = true)
            schedulePendingBookmarkSync(immediately = true)
            return saved
        }
    }
