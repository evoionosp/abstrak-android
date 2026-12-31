package org.evoionosp.abstrak.data.diagnostics
import android.content.Context
import android.net.Uri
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

        override suspend fun writeReport(): String? =
            withContext(ioDispatcher) {
                try {
                    uriOf(newReport())
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.w(e, "Writing the diagnostics report failed")
                    null
                }
            }

        override fun reportFileName(): String = fileName(ZonedDateTime.now(clock))

        override suspend fun saveReport(uri: String): String? =
            withContext(ioDispatcher) {
                try {
                    val report = newReport()
                    // truncated: the user can pick a file that's already there, and a longer one
                    checkNotNull(context.contentResolver.openOutputStream(Uri.parse(uri), "wt"))
                        .use { document -> report.inputStream().use { it.copyTo(document) } }
                    uriOf(report)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // its message can name the user's folders
                    Timber.w("Saving the diagnostics report failed: %s", e.causeClasses())
                    null
                }
            }

        /** Keeps only the report before it, which an app it was opened or shared with may still be reading. */
        private fun newReport(): File {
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
            files.reports
                .listFiles()
                ?.sortedBy { it.lastModified() }
                ?.dropLast(1)
                ?.forEach { it.delete() }
            return File(files.reports, fileName(now)).apply { writeText(report) }
        }

        private fun uriOf(report: File): String =
            FileProvider.getUriForFile(context, diagnosticsAuthority(context), report).toString()

        private fun fileName(now: ZonedDateTime): String = "abstrak-diagnostics-${FILE_STAMP.format(now)}.log"

        private companion object {
            val FILE_STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.ROOT)
        }
    }

/** The [DiagnosticsFileProvider]'s authority, from the application id, so debug builds have their own. */
internal fun diagnosticsAuthority(context: Context): String = "${context.packageName}.diagnostics"
