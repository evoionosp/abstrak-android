package org.evoionosp.abstrak.e2e.device

import java.io.File
import java.io.IOException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

data class ProcResult(
    val exitCode: Int,
    val stdout: String,
    val stderr: String,
) {
    val ok: Boolean get() = exitCode == 0
}

object Proc {
    fun run(
        command: List<String>,
        timeout: Duration = 60.seconds,
    ): ProcResult {
        val (code, out, err) = start(command, timeout)
        return ProcResult(code, out.toString(Charsets.UTF_8), err.toString(Charsets.UTF_8))
    }

    fun bytes(
        command: List<String>,
        timeout: Duration = 60.seconds,
    ): ByteArray {
        val (code, out, err) = start(command, timeout)
        check(code == 0) { "${command.joinToString(" ")} failed ($code): ${err.toString(Charsets.UTF_8)}" }
        return out
    }

    private fun start(
        command: List<String>,
        timeout: Duration,
    ): Triple<Int, ByteArray, ByteArray> {
        val process =
            ProcessBuilder(command)
                .redirectInput(ProcessBuilder.Redirect.PIPE)
                .start()
        process.outputStream.close()
        val out = CompletableFuture.supplyAsync { process.inputStream.readAllBytes() }
        val err = CompletableFuture.supplyAsync { process.errorStream.readAllBytes() }
        if (!process.waitFor(timeout.inWholeMilliseconds, TimeUnit.MILLISECONDS)) {
            process.destroyForcibly()
            error("Timed out after $timeout: ${command.joinToString(" ")}")
        }
        return Triple(process.exitValue(), out.get(), err.get())
    }
}

/**
 * The adb command line. [executable] is the adb to run (`e2e.adb`); each command says what it's for, which its
 * failure reports.
 */
class Adb(
    private val executable: String = "adb",
) {
    fun command(
        serial: String?,
        args: List<String>,
    ): List<String> =
        buildList {
            add(executable)
            if (serial != null) {
                add("-s")
                add(serial)
            }
            addAll(args)
        }

    fun run(
        serial: String?,
        reason: String,
        args: List<String>,
        timeout: Duration = 60.seconds,
    ): ProcResult = explainingFailure(reason) { Proc.run(command(serial, args), timeout) }

    fun bytes(
        serial: String?,
        reason: String,
        args: List<String>,
        timeout: Duration = 60.seconds,
    ): ByteArray = explainingFailure(reason) { Proc.bytes(command(serial, args), timeout) }

    /** Starts a long-running adb command (logcat) writing to [output]. */
    fun spawn(
        serial: String,
        reason: String,
        args: List<String>,
        output: File,
    ): Process =
        explainingFailure(reason) {
            ProcessBuilder(command(serial, args))
                .redirectOutput(ProcessBuilder.Redirect.appendTo(output))
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start()
        }

    fun devices(): List<String> =
        run(null, "list the devices the multi-device scenarios can use", listOf("devices"))
            .stdout
            .lines()
            .drop(1)
            .map { it.trim().split(Regex("\\s+")) }
            .filter { it.size >= 2 && it[1] == "device" }
            .map { it[0] }

    private inline fun <T> explainingFailure(
        reason: String,
        block: () -> T,
    ): T =
        try {
            block()
        } catch (e: IllegalStateException) {
            throw IllegalStateException("Couldn't $reason: ${e.message}", e)
        } catch (e: IOException) {
            throw IllegalStateException("Couldn't $reason: ${e.message}", e)
        }
}
