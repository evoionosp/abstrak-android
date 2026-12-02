package org.evoionosp.abstrak.data.di
import android.content.Context
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.time.Clock
import javax.inject.Singleton
import org.evoionosp.abstrak.data.diagnostics.DiagnosticsFiles
import org.evoionosp.abstrak.data.diagnostics.DiagnosticsLog
import org.evoionosp.abstrak.data.diagnostics.DiagnosticsRepositoryImpl
import org.evoionosp.abstrak.domain.diagnostics.DiagnosticsRepository

@Module
@InstallIn(SingletonComponent::class)
abstract class DiagnosticsModule {
    @Binds
    abstract fun bindDiagnosticsRepository(impl: DiagnosticsRepositoryImpl): DiagnosticsRepository

    companion object {
        @Provides
        @Singleton
        fun provideDiagnosticsFiles(
            @ApplicationContext context: Context,
        ): DiagnosticsFiles = DiagnosticsFiles(context)

        /** One log for the whole process: the file tree writes it and reports read it. */
        @Provides
        @Singleton
        fun provideDiagnosticsLog(files: DiagnosticsFiles): DiagnosticsLog = DiagnosticsLog(files)

        @Provides
        fun provideClock(): Clock = Clock.systemDefaultZone()
    }
}
