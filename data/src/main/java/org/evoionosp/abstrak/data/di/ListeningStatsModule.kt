package org.evoionosp.abstrak.data.di
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import org.evoionosp.abstrak.data.stats.local.ListeningSessionStoreImpl
import org.evoionosp.abstrak.data.stats.repository.ListeningStatsRepositoryImpl
import org.evoionosp.abstrak.data.stats.sync.WorkManagerListeningSyncScheduler
import org.evoionosp.abstrak.domain.stats.repository.ListeningSessionStore
import org.evoionosp.abstrak.domain.stats.repository.ListeningStatsRepository
import org.evoionosp.abstrak.domain.stats.sync.ListeningSyncScheduler
import org.evoionosp.abstrak.domain.stats.sync.PendingListeningFlusher
import org.evoionosp.abstrak.domain.stats.usecase.SendPendingListeningBeforeSignOut

@Module
@InstallIn(SingletonComponent::class)
abstract class ListeningStatsModule {
    @Binds
    abstract fun bindListeningStatsRepository(impl: ListeningStatsRepositoryImpl): ListeningStatsRepository

    @Binds
    abstract fun bindListeningSessionStore(impl: ListeningSessionStoreImpl): ListeningSessionStore

    @Binds
    abstract fun bindListeningSyncScheduler(impl: WorkManagerListeningSyncScheduler): ListeningSyncScheduler

    @Binds
    abstract fun bindPendingListeningFlusher(impl: SendPendingListeningBeforeSignOut): PendingListeningFlusher
}
