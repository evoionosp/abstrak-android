package org.evoionosp.abstrak.domain.session.usecase

import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import org.evoionosp.abstrak.domain.audiobook.repository.LastBookStore
import org.evoionosp.abstrak.domain.session.AccountDataLock
import org.evoionosp.abstrak.domain.session.CoverArtCache
import org.evoionosp.abstrak.domain.session.DownloadStore
import org.evoionosp.abstrak.domain.session.LocalCatalogCleaner
import org.evoionosp.abstrak.domain.session.LogoutStep
import org.evoionosp.abstrak.domain.session.LogoutStepFailure

/**
 * Removes an account's data from the device; every step runs even when one fails, and the failed ones come back
 * with their causes.
 * The catalog and the last book are cleared under [AccountDataLock], so a progress save already writing finishes first.
 */
class ClearAccountDataUseCase
    @Inject
    constructor(
        private val downloadStore: DownloadStore,
        private val coverArtCache: CoverArtCache,
        private val localCatalogCleaner: LocalCatalogCleaner,
        private val accountDataLock: AccountDataLock,
        private val lastBookStore: LastBookStore,
    ) {
        suspend operator fun invoke(): List<LogoutStepFailure> {
            val failures = mutableListOf<LogoutStepFailure>()
            runStep(LogoutStep.DELETE_DOWNLOADS, failures) { downloadStore.deleteAll() }
            runStep(LogoutStep.CLEAR_COVER_ART_CACHE, failures) { coverArtCache.clear() }
            runStep(
                LogoutStep.CLEAR_CATALOG_CACHE,
                failures,
            ) { accountDataLock.withLock { localCatalogCleaner.clear() } }
            runStep(LogoutStep.FORGET_LAST_BOOK, failures) { accountDataLock.withLock { lastBookStore.clear() } }
            return failures
        }
    }

/** Runs [action]; when it fails, the step goes into [failures] with its cause, which :domain doesn't log. */
internal suspend fun runStep(
    step: LogoutStep,
    failures: MutableList<LogoutStepFailure>,
    action: suspend () -> Unit,
) {
    try {
        action()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        failures += LogoutStepFailure(step, e)
    }
}
