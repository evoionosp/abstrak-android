package org.evoionosp.abstrak.domain.audiobook.usecase
import javax.inject.Inject
import org.evoionosp.abstrak.domain.server.ServerReachability

/**
 * Delivers the queued progress at once each time the server is back in reach (it answered, or the network came back),
 * as the saves held back meanwhile ([org.evoionosp.abstrak.domain.audiobook.sync.ProgressSendGate]) waited for it,
 * rather than at the queue's next retry. Runs as long as the app.
 */
class ResumeProgressDeliveryUseCase
    @Inject
    constructor(
        private val serverReachability: ServerReachability,
        private val schedulePendingProgressSync: SchedulePendingProgressSyncUseCase,
    ) {
        suspend operator fun invoke() {
            serverReachability.backInReach.collect { schedulePendingProgressSync(immediately = true) }
        }
    }
