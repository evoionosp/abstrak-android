package org.evoionosp.abstrak.data.di
import android.content.Context
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Named
import javax.inject.Singleton
import org.evoionosp.abstrak.data.audiobook.local.dao.AudiobookDao
import org.evoionosp.abstrak.data.audiobook.local.dao.AudiobookDetailDao
import org.evoionosp.abstrak.data.audiobook.local.dao.BookProgressDao
import org.evoionosp.abstrak.data.audiobook.local.dao.PendingProgressDao
import org.evoionosp.abstrak.data.bookmark.local.BookmarkDao
import org.evoionosp.abstrak.data.connectivity.AndroidConnectivityObserver
import org.evoionosp.abstrak.data.connectivity.AndroidDeviceNetworks
import org.evoionosp.abstrak.data.connectivity.LocalNetworkGate
import org.evoionosp.abstrak.data.connectivity.OfflineAwareConnectivityObserver
import org.evoionosp.abstrak.data.download.local.dao.TrackDownloadDao
import org.evoionosp.abstrak.data.library.local.dao.LibraryDao
import org.evoionosp.abstrak.data.library.local.dao.LibrarySyncStateDao
import org.evoionosp.abstrak.data.library.local.db.AbstrakDatabase
import org.evoionosp.abstrak.data.network.ServerReachabilityTracker
import org.evoionosp.abstrak.data.network.SystemHostResolver
import org.evoionosp.abstrak.data.stats.local.ListeningSessionDao
import org.evoionosp.abstrak.domain.connectivity.ConnectivityObserver
import org.evoionosp.abstrak.domain.server.ServerReachability
import org.evoionosp.abstrak.domain.server.localnetwork.DeviceNetworks
import org.evoionosp.abstrak.domain.server.localnetwork.HostResolver
import org.evoionosp.abstrak.domain.server.localnetwork.LocalNetworkAccess

@Module
@InstallIn(SingletonComponent::class)
abstract class ConnectivityModule {
    @Binds
    @Singleton
    abstract fun bindConnectivityObserver(impl: OfflineAwareConnectivityObserver): ConnectivityObserver

    @Binds
    @Singleton
    @Named(OfflineAwareConnectivityObserver.DEVICE_NETWORK)
    abstract fun bindDeviceNetworkObserver(impl: AndroidConnectivityObserver): ConnectivityObserver

    @Binds
    abstract fun bindServerReachability(impl: ServerReachabilityTracker): ServerReachability

    @Binds
    abstract fun bindLocalNetworkAccess(impl: LocalNetworkGate): LocalNetworkAccess

    @Binds
    abstract fun bindDeviceNetworks(impl: AndroidDeviceNetworks): DeviceNetworks

    @Binds
    abstract fun bindHostResolver(impl: SystemHostResolver): HostResolver
}

@Module
@InstallIn(SingletonComponent::class)
object LocalDataModule {
    @Provides
    @Singleton
    fun provideAbstrakDatabase(
        @ApplicationContext context: Context,
    ): AbstrakDatabase = AbstrakDatabase.build(context)

    @Provides
    fun provideLibraryDao(database: AbstrakDatabase): LibraryDao = database.libraryDao()

    @Provides
    fun provideAudiobookDao(database: AbstrakDatabase): AudiobookDao = database.audiobookDao()

    @Provides
    fun provideAudiobookDetailDao(database: AbstrakDatabase): AudiobookDetailDao = database.audiobookDetailDao()

    @Provides
    fun provideBookProgressDao(database: AbstrakDatabase): BookProgressDao = database.bookProgressDao()

    @Provides
    fun providePendingProgressDao(database: AbstrakDatabase): PendingProgressDao = database.pendingProgressDao()

    @Provides
    fun provideLibrarySyncStateDao(database: AbstrakDatabase): LibrarySyncStateDao = database.librarySyncStateDao()

    @Provides
    fun provideTrackDownloadDao(database: AbstrakDatabase): TrackDownloadDao = database.trackDownloadDao()

    @Provides
    fun provideBookmarkDao(database: AbstrakDatabase): BookmarkDao = database.bookmarkDao()

    @Provides
    fun provideListeningSessionDao(database: AbstrakDatabase): ListeningSessionDao = database.listeningSessionDao()
}
