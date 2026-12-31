package org.evoionosp.abstrak.download

import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.evoionosp.abstrak.data.connectivity.OfflineModeState
import org.evoionosp.abstrak.data.download.work.DownloadRecovery
import org.evoionosp.abstrak.domain.download.repository.DownloadRepository
import org.evoionosp.abstrak.domain.server.localnetwork.LocalNetworkAccess
import timber.log.Timber

/** Checks what's downloaded as the app starts, then puts what's queued back to work, then and whenever it can go on. */
@Singleton
class DownloadsCoordinator
    @Inject
    constructor(
        private val downloadRepository: DownloadRepository,
        private val downloadRecovery: DownloadRecovery,
        private val localNetworkAccess: LocalNetworkAccess,
        private val offlineModeState: OfflineModeState,
        @param:Named("application_scope") private val scope: CoroutineScope,
    ) {
        fun start() {
            scope.launch {
                checkStorage()
                downloadRecovery.follow(localNetworkAccess, offlineModeState.isEnabled)
            }
        }

        private suspend fun checkStorage() {
            try {
                downloadRepository.reconcileStorage()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // the queue goes on without it
                Timber.w(e, "The storage check of the downloads failed")
            }
        }
    }
