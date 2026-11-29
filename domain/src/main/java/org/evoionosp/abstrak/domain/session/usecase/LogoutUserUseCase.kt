package org.evoionosp.abstrak.domain.session.usecase
import javax.inject.Inject
import org.evoionosp.abstrak.domain.bookmark.sync.PendingBookmarksFlusher
import org.evoionosp.abstrak.domain.session.LogoutResult
import org.evoionosp.abstrak.domain.session.LogoutStep
import org.evoionosp.abstrak.domain.session.PlayerLogoutHandler
import org.evoionosp.abstrak.domain.session.SessionStore

class LogoutUserUseCase
    @Inject
    constructor(
        private val playerLogoutHandler: PlayerLogoutHandler,
        private val sessionStore: SessionStore,
        private val pendingBookmarksFlusher: PendingBookmarksFlusher,
        private val clearAccountData: ClearAccountDataUseCase,
    ) {
        suspend operator fun invoke(): LogoutResult {
            val failedSteps = mutableListOf<LogoutStep>()
            runStep(LogoutStep.STOP_PLAYBACK, failedSteps) { playerLogoutHandler.onLogout() }
            runStep(LogoutStep.SEND_BOOKMARKS, failedSteps) { pendingBookmarksFlusher.flush() }
            runStep(LogoutStep.CLEAR_SESSION, failedSteps) { sessionStore.clearSession() }
            val notCleared = clearAccountData()
            failedSteps += notCleared
            // Only once the account's data is gone does the next sign-in start clean, whoever it is.
            // Until then it stays the account's: another account's sign-in removes it first, or
            // doesn't sign in.
            if (notCleared.isEmpty()) {
                runStep(LogoutStep.FORGET_DATA_OWNER, failedSteps) { sessionStore.clearDataOwner() }
            }
            return LogoutResult(failedSteps.distinct())
        }
    }
