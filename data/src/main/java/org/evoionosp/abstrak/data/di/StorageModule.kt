package org.evoionosp.abstrak.data.di
import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Named
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import org.evoionosp.abstrak.data.connection.ConnectionPreferences
import org.evoionosp.abstrak.data.connection.ConnectionSettingsDataStore
import org.evoionosp.abstrak.data.session.LastBookDataStore
import org.evoionosp.abstrak.data.session.SessionDataStore
import org.evoionosp.abstrak.data.session.SessionPreferences
import org.evoionosp.abstrak.data.settings.AppSettingsDataStore
import org.evoionosp.abstrak.domain.audiobook.repository.LastBookStore
import org.evoionosp.abstrak.domain.auth.SessionRefreshCoordinator
import org.evoionosp.abstrak.domain.connection.ConnectionSettingsStore
import org.evoionosp.abstrak.domain.session.SessionOwnership
import org.evoionosp.abstrak.domain.session.SessionStore
import org.evoionosp.abstrak.domain.settings.AppSettingsStore

@Module
@InstallIn(SingletonComponent::class)
object StorageModule {
    @Provides
    @Singleton
    fun provideSessionStore(
        @ApplicationContext context: Context,
        @Named("io") ioDispatcher: CoroutineDispatcher,
    ): SessionStore = SessionDataStore(SessionPreferences.create(context), ioDispatcher)

    @Provides
    fun provideSessionOwnership(coordinator: SessionRefreshCoordinator): SessionOwnership = coordinator

    /** Kept with the session, so it stays out of backups as the session does. */
    @Provides
    @Singleton
    fun provideLastBookStore(
        @ApplicationContext context: Context,
        @Named("io") ioDispatcher: CoroutineDispatcher,
    ): LastBookStore = LastBookDataStore(SessionPreferences.create(context), ioDispatcher)

    @Provides
    @Singleton
    fun provideAppSettingsStore(
        @ApplicationContext context: Context,
    ): AppSettingsStore = AppSettingsDataStore(context)

    @Provides
    @Singleton
    fun provideConnectionSettingsStore(
        @ApplicationContext context: Context,
        @Named("io") ioDispatcher: CoroutineDispatcher,
    ): ConnectionSettingsStore = ConnectionSettingsDataStore(ConnectionPreferences.create(context), ioDispatcher)
}
