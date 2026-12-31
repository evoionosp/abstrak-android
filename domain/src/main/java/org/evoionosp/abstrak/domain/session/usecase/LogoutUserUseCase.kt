package org.evoionosp.abstrak.domain.session.usecase
import javax.inject.Inject
import org.evoionosp.abstrak.domain.bookmark.sync.PendingBookmarksFlusher
import org.evoionosp.abstrak.domain.session.LogoutResult
import org.evoionosp.abstrak.domain.session.LogoutStep
import org.evoionosp.abstrak.domain.session.LogoutStepFailure
import org.evoionosp.abstrak.domain.session.PlayerLogoutHandler
import org.evoionosp.abstrak.domain.session.SessionChangeLock
import org.evoionosp.abstrak.domain.session.SessionStore
import org.evoionosp.abstrak.domain.stats.sync.PendingListeningFlusher

class LogoutUserUseCase
    @Inject
    constructor(
        private val playerLogoutHandler: PlayerLogoutHandler,
        private val sessionStore: SessionStore,
        private val pendingBookmarksFlusher: PendingBookmarksFlusher,
        private val pendingListeningFlusher: PendingListeningFlusher,
        private val clearAccountData: ClearAccountDataUseCase,
        private val sessionChangeLock: SessionChangeLock,
    ) {
        suspend operator fun invoke(): LogoutResult =
            sessionChangeLock.withLock {
                val failures = mutableListOf<LogoutStepFailure>()
                runStep(LogoutStep.STOP_PLAYBACK, failures) { playerLogoutHandler.onLogout() }
                runStep(LogoutStep.SEND_BOOKMARKS, failures) { pendingBookmarksFlusher.flush() }
                runStep(LogoutStep.SEND_LISTENING, failures) { pendingListeningFlusher.flush() }
                runStep(LogoutStep.CLEAR_SESSION, failures) { sessionStore.clearSession() }
                val notCleared = clearAccountData()
                failures += notCleared
                // The owner stays until its data is gone, so another account's sign-in removes that data first.
                if (notCleared.isEmpty()) {
                    runStep(LogoutStep.FORGET_DATA_OWNER, failures) { sessionStore.clearDataOwner() }
                }
                LogoutResult(failures.distinctBy { it.step })
            }
    }
