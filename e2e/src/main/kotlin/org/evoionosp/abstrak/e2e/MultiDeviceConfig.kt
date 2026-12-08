package org.evoionosp.abstrak.e2e

import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * A run's settings: `-Pe2e.<name>=<value>` on the Gradle command line, or the environment variable
 * `E2E_<NAME>` (dots as underscores, upper case).
 *
 * - `e2e.devices`: the main phone's, work phone's and bedside phone's serials, comma separated. Default: the
 *   first three emulators adb lists, sorted. A physical phone is used only when named here: a run resets the app
 *   and changes the device's settings.
 * - `e2e.adb`: the adb to run. Default `adb`, from the PATH.
 * - `e2e.server`: the Audiobookshelf server as this machine reaches it. Default `http://localhost:13378`.
 * - `e2e.deviceServer`: the same server as the emulators reach it. Default `http://10.0.2.2:13378`.
 * - `e2e.browserServer`: the same server as the browser reaches it. Default `http://host.docker.internal:13378`
 *   for the browser in Docker, else `e2e.server`.
 * - `e2e.user`, `e2e.password`: the listener's account, created when missing. Default user `e2e-listener`; the
 *   password has no default.
 * - `e2e.adminUser`, `e2e.adminPassword`: an admin account, used only to create the listener's. Default user
 *   `e2e-admin`.
 * - `e2e.apk`: the APK installed on every phone before the first scenario; `none` installs nothing. Default: the
 *   play debug APK under app/build, when it's there.
 * - `e2e.package`: the app's application id. Default `org.evoionosp.abstrak.debug`.
 * - `e2e.browser`: `docker` (a Playwright server in Docker, the default), `local` (Playwright launches the
 *   installed Chrome) or the `ws://` address of a Playwright server already running.
 * - `e2e.reportDir`: where the run's report goes. Default `e2e/build/reports/multidevice/<time>`.
 */
data class MultiDeviceConfig(
    val deviceSerials: List<String>,
    val adb: String,
    val serverUrl: String,
    val deviceServerUrl: String,
    val browserServerUrl: String,
    val user: String,
    val password: String,
    val adminUser: String,
    val adminPassword: String?,
    val apk: File?,
    val packageName: String,
    val browser: String,
    val reportDir: File,
) {
    companion object {
        fun load(): MultiDeviceConfig {
            val repoRoot = File(setting("repoRoot") ?: "..").absoluteFile
            val browser = setting("browser") ?: "docker"
            val serverUrl = setting("server") ?: "http://localhost:13378"
            val defaultApk = File(repoRoot, "app/build/outputs/apk/play/debug/app-play-debug.apk")
            val apk =
                when (val value = setting("apk")) {
                    null -> defaultApk.takeIf { it.isFile }
                    "none" -> null
                    else -> File(value).absoluteFile
                }
            val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
            return MultiDeviceConfig(
                deviceSerials =
                    setting("devices")
                        ?.split(',')
                        ?.map { it.trim() }
                        ?.filter { it.isNotEmpty() }
                        .orEmpty(),
                adb = setting("adb") ?: "adb",
                serverUrl = serverUrl.trimEnd('/'),
                deviceServerUrl = (setting("deviceServer") ?: "http://10.0.2.2:13378").trimEnd('/'),
                browserServerUrl =
                    (setting("browserServer") ?: if (browser == "docker") DOCKER_HOST_SERVER else serverUrl)
                        .trimEnd('/'),
                user = setting("user") ?: "e2e-listener",
                password = setting("password") ?: error("Set the listener's password: -Pe2e.password or E2E_PASSWORD"),
                adminUser = setting("adminUser") ?: "e2e-admin",
                adminPassword = setting("adminPassword"),
                apk = apk,
                packageName = setting("package") ?: "org.evoionosp.abstrak.debug",
                browser = browser,
                reportDir =
                    setting("reportDir")?.let(::File)
                        ?: File(repoRoot, "e2e/build/reports/multidevice/$stamp"),
            )
        }

        private const val DOCKER_HOST_SERVER = "http://host.docker.internal:13378"

        private fun setting(name: String): String? =
            System.getProperty("e2e.$name")?.takeIf { it.isNotBlank() }
                ?: System
                    .getenv("E2E_" + name.replace(Regex("([a-z])([A-Z])"), "$1_$2").uppercase())
                    ?.takeIf { it.isNotBlank() }
    }
}
