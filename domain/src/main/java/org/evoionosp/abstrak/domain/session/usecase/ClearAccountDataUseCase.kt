package org.evoionosp.abstrak.domain.session.usecase

import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import org.evoionosp.abstrak.domain.session.AccountDataLock
import org.evoionosp.abstrak.domain.session.CoverArtCache
import org.evoionosp.abstrak.domain.session.DownloadStore
import org.evoionosp.abstrak.domain.session.LocalCatalogCleaner
import org.evoionosp.abstrak.domain.session.LogoutStep

/**
 * Removes everything on the device that belongs to an account: its downloads, cached covers, and
 * the catalog with the progress and bookmarks not yet sent. Run by a logout, and by a sign-in to
 * another account, whose library must not show the last one's books or send its changes. Every
 * step runs even when one fails; the failed ones come back. The catalog is cleared under
 * [AccountDataLock], so a progress save already writing finishes first and one that comes after
 * finds its session gone.
 */
class ClearAccountDataUseCase
    @Inject
    constructor(
        private val downloadStore: DownloadStore,
        private val coverArtCache: CoverArtCache,
        private val localCatalogCleaner: LocalCatalogCleaner,
        private val accountDataLock: AccountDataLock,
    ) {
        suspend operator fun invoke(): List<LogoutStep> {
            val failedSteps = mutableListOf<LogoutStep>()
            runStep(LogoutStep.DELETE_DOWNLOADS, failedSteps) { downloadStore.deleteAll() }
            runStep(LogoutStep.CLEAR_COVER_ART_CACHE, failedSteps) { coverArtCache.clear() }
            runStep(
                LogoutStep.CLEAR_CATALOG_CACHE,
                failedSteps,
            ) { accountDataLock.withLock { localCatalogCleaner.clear() } }
            return failedSteps
        }
    }

/** Runs [action], recording [step] as failed when it throws; cancellation still cancels. */
internal suspend fun runStep(
    step: LogoutStep,
    failedSteps: MutableList<LogoutStep>,
    action: suspend () -> Unit,
) {
    try {
        action()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        failedSteps += step
    }
}
