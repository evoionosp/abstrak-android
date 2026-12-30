package org.evoionosp.abstrak.data.diagnostics
import android.content.Context
import java.io.File
import java.time.Clock
import java.time.ZonedDateTime
import org.evoionosp.abstrak.domain.diagnostics.AppEnvironment

/**
 * Records an uncaught exception in a crash file of its own, written at once on the crashing thread, and
 * then hands it on to the handler that was there before, so Android still shows its dialog and Google
 * Play still counts the crash. It keeps the [KEPT] newest records, sanitized, and never throws.
 */
class CrashRecorder internal constructor(
    private val directory: File,
    private val environment: () -> AppEnvironment,
    private val next: Thread.UncaughtExceptionHandler?,
    private val clock: Clock,
) : Thread.UncaughtExceptionHandler {
    override fun uncaughtException(
        thread: Thread,
        throwable: Throwable,
    ) {
        try {
            record(thread, throwable)
        } catch (_: Throwable) {
            // the crash still reaches the handler below
        }
        next?.uncaughtException(thread, throwable)
    }

    private fun record(
        thread: Thread,
        throwable: Throwable,
    ) {
        val now = ZonedDateTime.now(clock)
        val build =
            try {
                environment().let { "App: ${it.appVersion}\nSystem: ${it.androidVersion}\nDevice: ${it.device}\n" }
            } catch (_: Exception) {
                ""
            }
        val text = "Crashed: ${DIAGNOSTICS_TIME.format(
            now,
        )}\n${build}Thread: ${thread.name}\n${throwable.stackTraceToString()}"
        synchronized(LOCK) {
            directory.mkdirs()
            val millis = now.toInstant().toEpochMilli()
            var file = File(directory, "$PREFIX$millis$SUFFIX")
            var clash = 0
            while (file.exists()) file = File(directory, "$PREFIX$millis-${++clash}$SUFFIX")
            file.writeText(LogSanitizer.sanitize(text))
            records(directory).dropLast(KEPT).forEach { it.delete() }
        }
    }

    companion object {
        const val KEPT = 3
        private const val PREFIX = "crash-"
        private const val SUFFIX = ".txt"
        private val LOCK = Any()

        /** Makes the recorder the default handler, ahead of the one already there. */
        fun install(context: Context) {
            val app = context.applicationContext ?: context
            Thread.setDefaultUncaughtExceptionHandler(
                CrashRecorder(
                    directory = DiagnosticsFiles(app).crashes,
                    environment = { app.readAppEnvironment() },
                    next = Thread.getDefaultUncaughtExceptionHandler(),
                    clock = Clock.systemDefaultZone(),
                ),
            )
        }

        /** The crash records, oldest first. */
        internal fun records(directory: File): List<File> =
            directory
                .listFiles { file -> file.name.startsWith(PREFIX) && file.name.endsWith(SUFFIX) }
                .orEmpty()
                .map { file ->
                    file to
                        file.name
                            .removePrefix(PREFIX)
                            .removeSuffix(SUFFIX)
                            .split('-')
                }.sortedWith(
                    compareBy({ (_, stamp) -> stamp[0].toLongOrNull() }, { (_, stamp) ->
                        stamp.getOrNull(1)?.toIntOrNull()
                            ?: 0
                    }),
                ).map { (file, _) -> file }

        /** What the records say, newest first. */
        internal fun recordedCrashes(directory: File): List<String> =
            records(directory).reversed().mapNotNull { file ->
                try {
                    file.readText()
                } catch (_: Exception) {
                    null
                }
            }
    }
}
