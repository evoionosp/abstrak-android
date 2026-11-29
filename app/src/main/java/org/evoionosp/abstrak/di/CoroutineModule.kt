package org.evoionosp.abstrak.di
import android.util.Log
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Named
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

@Module
@InstallIn(SingletonComponent::class)
object CoroutineModule {
    @Provides
    @Named("io")
    fun provideIoDispatcher(): CoroutineDispatcher = Dispatchers.IO

    @Provides
    @Named("default")
    fun provideDefaultDispatcher(): CoroutineDispatcher = Dispatchers.Default

    /** The main thread, for work a screen's state hears back from (as `viewModelScope` runs). */
    @Provides
    @Named("main")
    fun provideMainDispatcher(): CoroutineDispatcher = Dispatchers.Main.immediate

    /**
     * Work that outlives the screen that asked for it (a change and its Undo, a delete). One that
     * fails unexpectedly is logged rather than crashing the app, and the rest carry on.
     */
    @Provides
    @Singleton
    @Named("application_scope")
    fun provideApplicationScope(
        @Named("default") defaultDispatcher: CoroutineDispatcher,
    ): CoroutineScope =
        CoroutineScope(
            SupervisorJob() + defaultDispatcher +
                CoroutineExceptionHandler { _, error -> Log.w(TAG, "Application work failed", error) },
        )

    private const val TAG = "ApplicationScope"
}
