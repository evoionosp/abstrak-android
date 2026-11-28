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
            failedSteps += clearAccountData()
            // the account's data is gone, so the next sign-in starts clean whoever it is
            runStep(LogoutStep.CLEAR_SESSION, failedSteps) { sessionStore.clearDataOwner() }
            return LogoutResult(failedSteps.distinct())
        }
    }
