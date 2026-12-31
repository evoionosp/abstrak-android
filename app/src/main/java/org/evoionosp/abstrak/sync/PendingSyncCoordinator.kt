package org.evoionosp.abstrak.sync

import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import org.evoionosp.abstrak.domain.audiobook.usecase.ResumeProgressDeliveryUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.SchedulePendingProgressSyncUseCase
import org.evoionosp.abstrak.domain.bookmark.usecase.SchedulePendingBookmarkSyncUseCase
import org.evoionosp.abstrak.domain.connectivity.usecase.FollowOfflineModeUseCase
import org.evoionosp.abstrak.domain.stats.usecase.SchedulePendingListeningSyncUseCase

/**
 * Sends what waits on the device for the server: as the app starts, each time the server is back in reach, and as
 * offline mode turns off. Each has a job of its own, so one that fails holds none of the others back.
 */
@Singleton
class PendingSyncCoordinator
    @Inject
    constructor(
        private val schedulePendingProgressSync: SchedulePendingProgressSyncUseCase,
        private val schedulePendingBookmarkSync: SchedulePendingBookmarkSyncUseCase,
        private val schedulePendingListeningSync: SchedulePendingListeningSyncUseCase,
        private val resumeProgressDelivery: ResumeProgressDeliveryUseCase,
        private val followOfflineMode: FollowOfflineModeUseCase,
        @param:Named("application_scope") private val scope: CoroutineScope,
    ) {
        fun start() {
            scope.launch { schedulePendingProgressSync() }
            scope.launch { schedulePendingBookmarkSync() }
            scope.launch { schedulePendingListeningSync() }
            scope.launch { resumeProgressDelivery() }
            scope.launch { followOfflineMode().collect() }
        }
    }
