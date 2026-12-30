package org.evoionosp.abstrak.domain.connectivity.usecase
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.withIndex
import org.evoionosp.abstrak.domain.audiobook.usecase.SchedulePendingProgressSyncUseCase
import org.evoionosp.abstrak.domain.bookmark.usecase.SchedulePendingBookmarkSyncUseCase
import org.evoionosp.abstrak.domain.download.repository.DownloadRepository
import org.evoionosp.abstrak.domain.session.usecase.ObserveSessionUseCase
import org.evoionosp.abstrak.domain.settings.AppSettingsStore
import org.evoionosp.abstrak.domain.stats.usecase.SchedulePendingListeningSyncUseCase

/**
 * While collected, offline mode pauses downloads; turning it off resumes them and sends queued changes at once.
 * Signing out turns offline mode off, since signing back in needs the server.
 */
class FollowOfflineModeUseCase
    @Inject
    constructor(
        private val appSettingsStore: AppSettingsStore,
        private val observeSessionUseCase: ObserveSessionUseCase,
        private val downloadRepository: DownloadRepository,
        private val schedulePendingProgressSyncUseCase: SchedulePendingProgressSyncUseCase,
        private val schedulePendingBookmarkSyncUseCase: SchedulePendingBookmarkSyncUseCase,
        private val schedulePendingListeningSyncUseCase: SchedulePendingListeningSyncUseCase,
    ) {
        operator fun invoke(): Flow<Unit> = merge(followOfflineMode(), endOfflineModeOnSignOut())

        private fun followOfflineMode(): Flow<Unit> =
            appSettingsStore.settings
                .map { it.useOfflineMode }
                .distinctUntilChanged()
                .withIndex()
                .map { (index, isOffline) ->
                    if (isOffline) {
                        downloadRepository.pauseDownloads()
                    } else if (index > 0) {
                        downloadRepository.resumeDownloads()
                        schedulePendingProgressSyncUseCase(immediately = true)
                        schedulePendingBookmarkSyncUseCase(immediately = true)
                        schedulePendingListeningSyncUseCase(immediately = true)
                    }
                }

        private fun endOfflineModeOnSignOut(): Flow<Unit> =
            observeSessionUseCase()
                .filter { it == null }
                .map {
                    if (appSettingsStore.settings.first().useOfflineMode) {
                        appSettingsStore.setOfflineMode(false)
                    }
                }
    }
