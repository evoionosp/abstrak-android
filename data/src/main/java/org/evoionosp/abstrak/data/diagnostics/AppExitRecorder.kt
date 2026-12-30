package org.evoionosp.abstrak.data.diagnostics
import android.app.ActivityManager
import android.app.ActivityManager.RunningAppProcessInfo
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import androidx.annotation.RequiresApi
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.InputStream
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import timber.log.Timber

/** How an earlier run of the app ended, as Android keeps it (API 30 and later). */
internal data class AppExit(
    /** One of [ApplicationExitInfo]'s `REASON_` values. */
    val reason: Int,
    val timestampMillis: Long,
    /** The process's importance when it ended: in the foreground, a foreground service, cached. */
    val importance: Int,
    /** The signal that ended it, or its exit code. */
    val status: Int,
    val description: String?,
    /** An ANR's trace, as text; opened only for an ANR that gets recorded. */
    val openTrace: () -> InputStream?,
)

/**
 * Records how earlier runs of the app ended where the uncaught-exception handler couldn't see it: an ANR, a native
 * crash, or the system killing the app while it was in use. Each exit since the last one read becomes a record of its
 * own in no-backup storage, an ANR's with an excerpt of its trace, and the newest [KEPT] stay. Normal exits, the
 * system reclaiming an idle app and Java crashes, which [CrashRecorder] records, are left out.
 */
@Singleton
class AppExitRecorder internal constructor(
    private val files: DiagnosticsFiles,
    private val history: () -> List<AppExit>,
    private val zone: () -> ZoneId,
    private val ioDispatcher: CoroutineDispatcher,
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        files: DiagnosticsFiles,
        @Named("io") ioDispatcher: CoroutineDispatcher,
    ) : this(
        files = files,
        history = { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) context.appExitHistory() else emptyList() },
        zone = ZoneId::systemDefault,
        ioDispatcher = ioDispatcher,
    )

    /** Records the exits Android kept since the last time; it never throws. */
    suspend fun recordNewExits() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        withContext(ioDispatcher) {
            try {
                record()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Reading how the app's earlier runs ended failed")
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    internal fun record() {
        val exits = history().sortedBy { it.timestampMillis }
        val readUpTo = files.exitsReadUpTo.readMillis()
        exits
            .filter { readUpTo == null || it.timestampMillis > readUpTo }
            .filter(::isWorthRecording)
            .forEach(::write)
        records(files.exits).dropLast(KEPT).forEach { it.delete() }
        exits.lastOrNull()?.let { newest ->
            files.directory.mkdirs()
            files.exitsReadUpTo.writeText(newest.timestampMillis.toString())
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun write(exit: AppExit) {
        val ended = DIAGNOSTICS_TIME.format(Instant.ofEpochMilli(exit.timestampMillis).atZone(zone()))
        val text =
            buildString {
                appendLine("Ended: $ended")
                appendLine("Reason: ${reasonLabel(exit)}")
                appendLine("State: ${stateLabel(exit.importance)} (importance ${exit.importance})")
                exit.description?.takeIf { it.isNotBlank() }?.let { appendLine("Description: ${it.trim()}") }
                if (exit.reason == ApplicationExitInfo.REASON_ANR) {
                    readTrace(exit)?.let { trace ->
                        appendLine("Trace, main thread first:")
                        appendLine(anrTraceExcerpt(trace))
                    }
                }
            }
        files.exits.mkdirs()
        // named by when the run ended, so reading the same exit twice writes the same record
        File(files.exits, "$PREFIX${exit.timestampMillis}$SUFFIX").writeText(LogSanitizer.sanitize(text))
        Timber.i("Recorded how an earlier run ended: %s at %s", reasonLabel(exit), ended)
    }

    private fun readTrace(exit: AppExit): String? =
        try {
            exit.openTrace()?.bufferedReader()?.use { reader ->
                val buffer = CharArray(MAX_TRACE_READ_CHARS)
                var length = 0
                while (length < buffer.size) {
                    val read = reader.read(buffer, length, buffer.size - length)
                    if (read < 0) break
                    length += read
                }
                String(buffer, 0, length)
            }
        } catch (e: Exception) {
            Timber.w(e, "Reading the trace of an earlier ANR failed")
            null
        }

    companion object {
        const val KEPT = 5
        private const val PREFIX = "exit-"
        private const val SUFFIX = ".txt"
        private const val MAX_TRACE_READ_CHARS = 2_000_000

        /** The records, oldest first. */
        internal fun records(directory: File): List<File> =
            directory
                .listFiles { file -> file.name.startsWith(PREFIX) && file.name.endsWith(SUFFIX) }
                .orEmpty()
                .sortedBy {
                    it.name
                        .removePrefix(PREFIX)
                        .removeSuffix(SUFFIX)
                        .toLongOrNull() ?: 0L
                }

        /** What the records say, newest first. */
        internal fun recordedExits(directory: File): List<String> =
            records(directory).reversed().mapNotNull { file ->
                try {
                    file.readText()
                } catch (_: Exception) {
                    null
                }
            }
    }
}

/**
 * Whether an exit says something went wrong. Android ends an idle app in the background to reclaim memory all the
 * time, so a kill counts only while the app was in use; Java crashes are [CrashRecorder]'s.
 */
@RequiresApi(Build.VERSION_CODES.R)
internal fun isWorthRecording(exit: AppExit): Boolean =
    when (exit.reason) {
        ApplicationExitInfo.REASON_ANR,
        ApplicationExitInfo.REASON_CRASH_NATIVE,
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE,
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE,
        -> true

        ApplicationExitInfo.REASON_LOW_MEMORY,
        ApplicationExitInfo.REASON_SIGNALED,
        -> exit.importance < RunningAppProcessInfo.IMPORTANCE_CACHED

        else -> false
    }

@RequiresApi(Build.VERSION_CODES.R)
private fun reasonLabel(exit: AppExit): String =
    when (exit.reason) {
        ApplicationExitInfo.REASON_ANR -> "ANR, the app stopped responding"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "native crash"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "killed by the system for low memory"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "killed by the system for excessive resource use"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "failed to start"
        ApplicationExitInfo.REASON_SIGNALED -> "killed by signal ${exit.status}"
        else -> "reason ${exit.reason}"
    }

@RequiresApi(Build.VERSION_CODES.R)
private fun stateLabel(importance: Int): String =
    when {
        importance <= RunningAppProcessInfo.IMPORTANCE_FOREGROUND -> "in the foreground"
        importance <= RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE -> "in the background, playing or downloading"
        importance <= RunningAppProcessInfo.IMPORTANCE_VISIBLE -> "visible behind another app"
        importance <= RunningAppProcessInfo.IMPORTANCE_PERCEPTIBLE -> "in the background, perceptible"
        importance <= RunningAppProcessInfo.IMPORTANCE_SERVICE -> "in the background, running a service"
        importance < RunningAppProcessInfo.IMPORTANCE_CACHED -> "in the background"
        else -> "in the background, idle"
    }

/**
 * An ANR trace with its main thread first, then the rest in order, cut at about [maxChars] and sanitized: the threads
 * are blocks between blank lines, each starting with its quoted name.
 */
internal fun anrTraceExcerpt(
    trace: String,
    maxChars: Int = MAX_TRACE_CHARS,
): String {
    val blocks = trace.replace("\r\n", "\n").split(BLANK_LINES).filter { it.isNotBlank() }
    val main = blocks.filter { it.trimStart().startsWith(MAIN_THREAD) }
    val ordered = (main + (blocks - main.toSet())).joinToString("\n\n") { it.trimEnd() }
    val sanitized = LogSanitizer.sanitize(ordered)
    if (sanitized.length <= maxChars) return sanitized
    val cut = sanitized.lastIndexOf('\n', maxChars).takeIf { it > 0 } ?: maxChars
    return sanitized.substring(0, cut) + "\n(trace cut at ${maxChars / CHARS_PER_KB} KB)"
}

private const val MAX_TRACE_CHARS = 32 * 1024
private const val CHARS_PER_KB = 1024
private const val MAIN_THREAD = "\"main\""
private val BLANK_LINES = Regex("\n[ \t]*\n")

@RequiresApi(Build.VERSION_CODES.R)
private fun Context.appExitHistory(): List<AppExit> {
    val manager = getSystemService(ActivityManager::class.java) ?: return emptyList()
    return manager.getHistoricalProcessExitReasons(packageName, 0, 0).map { info ->
        AppExit(
            reason = info.reason,
            timestampMillis = info.timestamp,
            importance = info.importance,
            status = info.status,
            description = info.description,
            openTrace = { info.traceInputStream },
        )
    }
}

private fun File.readMillis(): Long? =
    try {
        if (isFile) readText().trim().toLongOrNull() else null
    } catch (_: Exception) {
        null
    }
