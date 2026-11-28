package org.evoionosp.abstrak.domain.session.usecase
import javax.inject.Inject
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.session.SessionStore

/**
 * Saves the session a sign-in made. Signing in to a different account than the one the local data
 * belongs to removes that data first ([ClearAccountDataUseCase]): its books, downloads, and the
 * progress and bookmarks not yet sent, which would otherwise go to the new account's server as if
 * they were its own. The same account signing back in after its session expired keeps everything.
 */
class SaveSessionUseCase
    @Inject
    constructor(
        private val sessionStore: SessionStore,
        private val clearAccountData: ClearAccountDataUseCase,
    ) {
        suspend operator fun invoke(session: LoginSession): LoginSession {
            if (sessionStore.dataOwner() != session.accountKey) clearAccountData()
            return sessionStore.saveSession(session)
        }
    }
