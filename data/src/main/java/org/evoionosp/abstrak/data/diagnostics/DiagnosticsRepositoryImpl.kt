package org.evoionosp.abstrak.data.diagnostics
import android.content.Context
import androidx.core.content.FileProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.time.Clock
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import org.evoionosp.abstrak.domain.diagnostics.AppEnvironment
import org.evoionosp.abstrak.domain.diagnostics.DiagnosticsRepository
import timber.log.Timber

@Singleton
class DiagnosticsRepositoryImpl
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val files: DiagnosticsFiles,
        private val log: DiagnosticsLog,
        private val clock: Clock,
        @param:Named("io") private val ioDispatcher: CoroutineDispatcher,
    ) : DiagnosticsRepository {
        override val environment: AppEnvironment by lazy { context.readAppEnvironment() }

        /** Only the newest report is kept: writing one deletes those before it. */
        override suspend fun writeReport(): String? =
            withContext(ioDispatcher) {
                try {
                    val now = ZonedDateTime.now(clock)
                    val report =
                        diagnosticsReport(
                            environment = environment,
                            writtenAt = now,
                            crashes = CrashRecorder.recordedCrashes(files.crashes),
                            exits = AppExitRecorder.recordedExits(files.exits),
                            log = log.read(),
                        )
                    files.reports.mkdirs()
                    files.reports.listFiles()?.forEach { it.delete() }
                    val file = File(files.reports, "abstrak-diagnostics-${FILE_STAMP.format(now)}.txt")
                    file.writeText(report)
                    FileProvider.getUriForFile(context, diagnosticsAuthority(context), file).toString()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.w(e, "Writing the diagnostics report failed")
                    null
                }
            }

        private companion object {
            val FILE_STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.ROOT)
        }
    }

/** The [DiagnosticsFileProvider]'s authority, from the application id, so debug builds have their own. */
internal fun diagnosticsAuthority(context: Context): String = "${context.packageName}.diagnostics"
