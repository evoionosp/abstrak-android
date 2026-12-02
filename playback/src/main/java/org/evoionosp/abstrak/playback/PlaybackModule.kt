package org.evoionosp.abstrak.playback
import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.components.ServiceComponent
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.android.scopes.ServiceScoped
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.evoionosp.abstrak.data.network.ManagedOkHttpClients
import org.evoionosp.abstrak.domain.session.PlayerLogoutHandler
import org.evoionosp.abstrak.domain.session.SessionStore

internal const val AUTHORIZATION_HEADER = "Authorization"

internal suspend fun SessionStore.currentAccessToken(): String = session.first()?.accessToken.orEmpty()

internal fun authorizationHeaders(accessToken: String): Map<String, String> =
    mapOf(AUTHORIZATION_HEADER to "Bearer $accessToken")

/** [upstream] with the session's access token on every request. */
@OptIn(UnstableApi::class)
internal fun SessionStore.authorized(upstream: DataSource.Factory): DataSource.Factory =
    ResolvingDataSource.Factory(upstream) { dataSpec ->
        val token = runBlocking { currentAccessToken() }
        dataSpec.withRequestHeaders(authorizationHeaders(token))
    }

@Module
@InstallIn(ServiceComponent::class)
object PlaybackModule {
    @OptIn(UnstableApi::class)
    @Provides
    @ServiceScoped
    fun provideDataSourceFactory(
        @ApplicationContext context: Context,
        sessionStore: SessionStore,
        httpClients: ManagedOkHttpClients,
    ): DataSource.Factory =
        DefaultDataSource.Factory(
            context,
            sessionStore.authorized(OkHttpDataSource.Factory(httpClients.streamCallFactory)),
        )

    @OptIn(UnstableApi::class)
    @Provides
    @ServiceScoped
    fun provideExoPlayer(
        @ApplicationContext context: Context,
        dataSourceFactory: DataSource.Factory,
        streamHealth: StreamHealth,
    ): ExoPlayer =
        ExoPlayer
            .Builder(context)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(dataSourceFactory).setLoadErrorHandlingPolicy(StreamLoadPolicy(streamHealth)),
            )
            // Speech pauses rather than ducks for another app's sound or a call, and resumes after a short one.
            .setAudioAttributes(
                AudioAttributes
                    .Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
                    .build(),
                true,
            )
            // unplugging headphones or a Bluetooth headset pauses instead of playing out loud
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
}

@Module
@InstallIn(SingletonComponent::class)
internal object PlaybackConnectionBindings {
    @Provides
    @Singleton
    fun provideConnectionScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    @Provides
    @Singleton
    fun provideControllerConnector(impl: SessionMediaControllerConnector): MediaControllerConnector = impl

    @Provides
    @Singleton
    fun providePlayerLogoutHandler(impl: PlaybackConnectionLogoutHandler): PlayerLogoutHandler = impl

    @Provides
    @Singleton
    fun provideLastBookRestore(connection: PlaybackConnection): LastBookRestore = connection

    @Provides
    @Singleton
    fun providePlaybackClock(): PlaybackClock = PlaybackClock(System::currentTimeMillis)
}
