package org.evoionosp.abstrak.domain.session.usecase

import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import org.evoionosp.abstrak.domain.session.AccountDataLock
import org.evoionosp.abstrak.domain.session.CoverArtCache
import org.evoionosp.abstrak.domain.session.DownloadStore
import org.evoionosp.abstrak.domain.session.LocalCatalogCleaner
import org.evoionosp.abstrak.domain.session.LogoutStep

/**
 * Removes an account's data from the device; every step runs even when one fails, and the failed ones come back.
 * The catalog is cleared under [AccountDataLock], so a progress save already writing finishes first.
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
