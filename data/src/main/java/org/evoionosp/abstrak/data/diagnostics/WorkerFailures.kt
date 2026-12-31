package org.evoionosp.abstrak.data.diagnostics
import androidx.work.ListenableWorker
import kotlinx.coroutines.CancellationException
import timber.log.Timber

/**
 * Runs a worker's [work]. Whatever it throws that nothing in it expected is logged as a warning with the attempt and
 * fails the run, as WorkManager would have, though WorkManager logs it only to logcat. Cancellation passes through.
 */
internal suspend fun ListenableWorker.loggingUnexpectedFailures(
    logCauseClassesOnly: Boolean = false,
    work: suspend () -> ListenableWorker.Result,
): ListenableWorker.Result =
    try {
        work()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        if (logCauseClassesOnly) {
            Timber.w(
                "%s failed unexpectedly on attempt %d (%s)",
                javaClass.simpleName,
                runAttemptCount + 1,
                e.causeClasses(),
            )
        } else {
            Timber.w(e, "%s failed unexpectedly on attempt %d", javaClass.simpleName, runAttemptCount + 1)
        }
        ListenableWorker.Result.failure()
    }
