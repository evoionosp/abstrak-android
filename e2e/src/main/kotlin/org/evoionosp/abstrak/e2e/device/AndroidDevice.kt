package org.evoionosp.abstrak.e2e.device

import java.io.File
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import org.opentest4j.TestAbortedException

/** One emulator or phone, through adb: input, network, screen, media session and logs. */
class AndroidDevice(
    val serial: String,
    private val adb: Adb,
) {
    val sdk: Int by lazy { shell("getprop ro.build.version.sdk", "read the Android version").trim().toInt() }
    val model: String by lazy { shell("getprop ro.product.model", "read the device model").trim() }

    fun shell(
        command: String,
        reason: String,
        timeout: Duration = 60.seconds,
    ): String {
        val result = shellResult(command, reason, timeout)
        check(result.ok) {
            val output = result.stderr.ifBlank { result.stdout }
            "$serial couldn't $reason: `$command` failed (${result.exitCode}): $output"
        }
        return result.stdout
    }

    fun shellResult(
        command: String,
        reason: String,
        timeout: Duration = 60.seconds,
    ): ProcResult = adb.run(serial, reason, listOf("shell", command), timeout)

    fun adb(
        reason: String,
        vararg args: String,
        timeout: Duration = 120.seconds,
    ): ProcResult = adb.run(serial, reason, args.toList(), timeout)

    fun bytes(
        reason: String,
        vararg args: String,
    ): ByteArray = adb.bytes(serial, reason, args.toList())

    fun spawn(
        reason: String,
        args: List<String>,
        output: File,
    ): Process = adb.spawn(serial, reason, args, output)

    /** The screen's accessibility tree, from a UiAutomator dump. */
    fun ui(): UiTree {
        var lastError = ""
        repeat(UI_DUMP_ATTEMPTS) {
            val result =
                adb.run(
                    serial,
                    "read the screen",
                    listOf("exec-out", "uiautomator", "dump", "/dev/tty"),
                    timeout = 30.seconds,
                )
            if (result.stdout.contains("</hierarchy>")) return UiTree.parse(result.stdout)
            lastError = result.stdout.ifBlank { result.stderr }
            Thread.sleep(400)
        }
        error("$serial: couldn't read the screen: $lastError")
    }

    /** Polls the screen until [predicate] holds, returning the tree it held on. */
    fun waitForUi(
        what: String,
        timeout: Duration = 20.seconds,
        predicate: (UiTree) -> Boolean,
    ): UiTree {
        val start = TimeSource.Monotonic.markNow()
        var last: UiTree? = null
        while (start.elapsedNow() < timeout) {
            val tree = ui()
            if (predicate(tree)) return tree
            dismissSystemDialog(tree)
            last = tree
            Thread.sleep(300)
        }
        error("$serial: timed out after $timeout waiting for $what. On screen: ${last?.texts()?.take(40)}")
    }

    fun tap(
        x: Int,
        y: Int,
    ) {
        shell("input tap $x $y", "tap the screen as the listener would")
    }

    fun tap(node: UiNode) {
        val target = node.clickTarget
        tap(target.bounds.centerX, target.bounds.centerY)
    }

    fun key(code: String) {
        shell("input keyevent $code", "press a key as the listener would")
    }

    fun text(value: String) {
        // `input text` reads %s as a space; the shell needs the rest quoted
        val escaped = value.replace("%", "\\%").replace(" ", "%s").replace("'", "'\\''")
        shell("input text '$escaped'", "type into a field as the listener would")
    }

    /** Clears the focused field: its end, then enough deletes. */
    fun clearFocusedField(length: Int = 60) {
        key("KEYCODE_MOVE_END")
        shell("input keyevent " + List(length) { "KEYCODE_DEL" }.joinToString(" "), "clear a text field")
    }

    fun screenshot(file: File) {
        file.parentFile.mkdirs()
        file.writeBytes(bytes("save a screenshot for the scenario report", "exec-out", "screencap", "-p"))
    }

    /**
     * How far this machine's clock is ahead of the device's wall clock, in ms: the app stamps saves (lastUpdate) and its
     * log with the device's clock, so the timeline shifts device times by this to line them up with everything else.
     */
    fun clockOffsetMillis(): Long {
        val before = System.currentTimeMillis()
        val device = shell("echo \$EPOCHREALTIME", "measure the device clock against this machine's").trim().toDouble()
        val after = System.currentTimeMillis()
        return (before + after) / 2 - (device * 1000).toLong()
    }

    /** The device's own clock behind SystemClock.elapsedRealtime, which media session states are stamped with. */
    fun elapsedRealtimeMs(): Long =
        (
            shell(
                "cat /proc/uptime",
                "read the device clock for media session positions",
            ).trim().split(" ")[0].toDouble() *
                1000
        ).toLong()

    fun airplaneMode(on: Boolean) {
        shell(
            "cmd connectivity airplane-mode ${if (on) "enable" else "disable"}",
            "take the phone off or back on the network",
        )
        if (on) {
            waitFor("the network to go", 20.seconds) { !isOnline() }
        } else {
            waitFor("the network to come back", 60.seconds) { isOnline() }
        }
    }

    /** Delays every packet of an emulator's network by [millis] (0 for none), as a slow link to a home server would. */
    fun networkDelay(millis: Int) {
        if (!serial.startsWith("emulator-")) return
        adb.run(
            serial,
            "slow the phone's network down to simulate a slow server",
            listOf("emu", "network", "delay", millis.toString()),
        )
    }

    fun isAirplaneModeOn(): Boolean =
        shell("cmd connectivity airplane-mode", "check the airplane mode switch").trim() == "enabled"

    /** Whether the phone reaches the host the emulator's server address points at. */
    fun isOnline(): Boolean =
        shellResult("ping -c1 -W1 10.0.2.2 >/dev/null 2>&1", "check whether the phone has a network", 10.seconds).ok

    /** Whether Android counts one of the phone's networks as reaching the internet (VALIDATED). */
    fun isNetworkValidated(): Boolean =
        shell("dumpsys connectivity", "check whether Android counts the network as reaching the internet")
            .lineSequence()
            .filter { it.trimStart().startsWith("NetworkAgentInfo{") }
            .any { VALIDATED.containsMatchIn(it) }

    /**
     * Makes sure Android counts the phone's network as reaching the internet, as on a phone with working internet.
     * JobScheduler runs WorkManager's network-bound work (downloads, queued progress, bookmarks) only on a validated
     * network, and an emulator that can't reach Google's connectivity check never gets one, so the check is turned off
     * (`captive_portal_mode` 0), which validates a network without probing it.
     */
    fun ensureValidatedNetwork() {
        if (isAirplaneModeOn()) airplaneMode(false)
        if (becomes(10.seconds) { isNetworkValidated() }) return
        val leftovers =
            PROBE_SETTINGS.joinToString("; ") {
                "[ \"$(settings get global $it)\" = $NO_INTERNET_PROBE ] && settings delete global $it"
            }
        shell(
            "settings put global captive_portal_mode 0; $leftovers; true",
            "let background work run on the test network",
        )
        recreateNetworks()
        waitFor("the network to count as reaching the internet", 30.seconds) { isNetworkValidated() }
    }

    /**
     * Runs [block] while Android sees the phone's network as one without internet access, as a home network whose
     * internet is down while the server on it still answers: the connectivity check probes a closed port on the host.
     */
    fun <T> withoutInternet(block: () -> T): T {
        val mode = shell("settings get global captive_portal_mode", "read the connectivity check's setting").trim()
        shell(
            "settings put global captive_portal_mode 1; " +
                PROBE_SETTINGS.joinToString("; ") { "settings put global $it $NO_INTERNET_PROBE" },
            "make the test network look like one without internet access",
        )
        try {
            recreateNetworks()
            if (becomes(10.seconds) { isNetworkValidated() }) {
                throw TestAbortedException(
                    "$serial: its network still counts as reaching the internet with the check pointed away",
                )
            }
            return block()
        } finally {
            val restore =
                when (mode) {
                    "null" -> "settings delete global captive_portal_mode"
                    else -> "settings put global captive_portal_mode $mode"
                }
            shell(
                PROBE_SETTINGS.joinToString("; ") { "settings delete global $it" } + "; $restore",
                "restore the test network's connectivity check",
            )
            recreateNetworks()
            ensureValidatedNetwork()
        }
    }

    /** Turns the radios off and on, so Android sets the networks up again under changed settings. */
    private fun recreateNetworks() {
        airplaneMode(true)
        airplaneMode(false)
    }

    /** Polls [condition] each second until it holds or [timeout] passes; returns whether it held. */
    fun becomes(
        timeout: Duration,
        condition: () -> Boolean,
    ): Boolean {
        val start = TimeSource.Monotonic.markNow()
        while (start.elapsedNow() < timeout) {
            if (condition()) return true
            Thread.sleep(1000)
        }
        return condition()
    }

    /**
     * Keeps the screen on and unlocked, so scenarios don't stall on a sleeping emulator. A device locked with a PIN,
     * pattern or password stops the run here: its lock screen can't be dismissed, and turns the screen off in seconds.
     */
    fun keepAwake() {
        val credential =
            shellResult("dumpsys lock_settings", "check the test device has no lock screen PIN, pattern or password")
                .stdout
                .lineSequence()
                .map { it.trim() }
                .firstOrNull { it.startsWith("CredentialType:") }
                ?.substringAfter(':')
                ?.trim()
        check(credential == null || credential == "NONE") {
            val kind = if (credential == "PIN") "PIN" else credential?.lowercase()
            "$serial is locked with a $kind, which the scenarios can't get past: remove it in the device's " +
                "security settings, or name other devices with -Pe2e.devices"
        }
        shell(
            "svc power stayon true; settings put system screen_off_timeout 1800000; input keyevent KEYCODE_WAKEUP; " +
                "wm dismiss-keyguard",
            "keep the test device awake and unlocked",
        )
    }

    /** Sends a media button press the way a headset, the lock screen or a car would. */
    fun mediaButton(action: String) {
        shell("cmd media_session dispatch $action", "press a media button as a headset or the lock screen would")
    }

    fun mediaSession(packageName: String): MediaSessionState? {
        val out =
            shell("cat /proc/uptime; dumpsys media_session", "read the app's media session to know where it plays")
        val uptime =
            (
                out
                    .lineSequence()
                    .first()
                    .trim()
                    .split(" ")[0]
                    .toDouble() * 1000
            ).toLong()
        return MediaSessionState.parse(out, packageName, uptime)
    }

    /** Taps through dialogs the system can put over the app on a busy emulator (an ANR, a crash prompt). */
    fun dismissSystemDialog(tree: UiTree = ui()): String? {
        val title =
            tree.find { it.text.endsWith("isn't responding") || it.text.endsWith("keeps stopping") } ?: return null
        val button = tree.text("Wait") ?: tree.text("Close app") ?: tree.text("OK") ?: return null
        tap(button)
        return title.text
    }

    fun waitFor(
        what: String,
        timeout: Duration,
        poll: Duration = 500.milliseconds,
        condition: () -> Boolean,
    ) {
        val start = TimeSource.Monotonic.markNow()
        while (start.elapsedNow() < timeout) {
            if (condition()) return
            Thread.sleep(poll.inWholeMilliseconds)
        }
        error("$serial: timed out after $timeout waiting for $what")
    }

    private companion object {
        const val UI_DUMP_ATTEMPTS = 5
        val VALIDATED = Regex("""Capabilities: [A-Z_&]*\bVALIDATED\b""")
        val PROBE_SETTINGS =
            listOf(
                "captive_portal_http_url",
                "captive_portal_https_url",
                "captive_portal_fallback_url",
                "captive_portal_other_fallback_urls",
            )

        // nothing listens on the discard port of the host, so every probe of the connectivity check fails at once
        const val NO_INTERNET_PROBE = "http://10.0.2.2:9/generate_204"
    }
}

enum class PlayState { NONE, STOPPED, PAUSED, PLAYING, FAST_FORWARDING, REWINDING, BUFFERING, ERROR, CONNECTING, OTHER }

/** The app's platform media session as `dumpsys media_session` shows it: what the system UI and a car see. */
data class MediaSessionState(
    val state: PlayState,
    val positionMs: Long,
    val speed: Float,
    val updatedAtElapsedMs: Long,
    val activeItemIndex: Int,
    val description: String,
    val queueSize: Int?,
    val sampledAtElapsedMs: Long,
) {
    /** Where the current track is now, moved on by the time since the session last reported it. */
    val positionNowMs: Long
        get() =
            if (state == PlayState.PLAYING) {
                positionMs + ((sampledAtElapsedMs - updatedAtElapsedMs) * speed).toLong()
            } else {
                positionMs
            }

    companion object {
        private val stateLine =
            Regex(
                """state=PlaybackState \{state=(?:([A-Z_]+)\()?(\d+)\)?, position=(-?\d+), """ +
                    """buffered position=-?\d+, speed=([\d.]+), updated=(\d+).*?active item id=(-?\d+)""",
            )
        private val queueLine = Regex("""queueTitle=.*, size=(\d+)""")

        fun parse(
            dump: String,
            packageName: String,
            sampledAtElapsedMs: Long,
        ): MediaSessionState? {
            val lines = dump.lines()
            val sessions =
                lines.indices.filter { lines[it].trim() == "package=$packageName" }.map { packageLine ->
                    val indent = lines[packageLine].indexOfFirst { !it.isWhitespace() }
                    val block =
                        lines
                            .drop(packageLine)
                            .takeWhile { line -> line.isBlank() || line.indexOfFirst { !it.isWhitespace() } >= indent }
                    block
                }
            val block =
                sessions.lastOrNull { lines -> lines.any { it.trim() == "active=true" } } ?: sessions.lastOrNull()
                    ?: return null
            val stateMatch = block.firstNotNullOfOrNull { stateLine.find(it) } ?: return null
            val (_, code, position, speed, updated, active) = stateMatch.destructured
            val description =
                block
                    .firstOrNull {
                        it.trim().startsWith("metadata:")
                    }?.substringAfter("description=")
                    ?.trim()
                    .orEmpty()
            val queueSize =
                block
                    .firstNotNullOfOrNull { queueLine.find(it) }
                    ?.groupValues
                    ?.get(1)
                    ?.toInt()
            return MediaSessionState(
                state = stateOf(code.toInt()),
                positionMs = position.toLong(),
                speed = speed.toFloat(),
                updatedAtElapsedMs = updated.toLong(),
                activeItemIndex = active.toInt(),
                description = description,
                queueSize = queueSize,
                sampledAtElapsedMs = sampledAtElapsedMs,
            )
        }

        private fun stateOf(code: Int): PlayState =
            when (code) {
                0 -> PlayState.NONE
                1 -> PlayState.STOPPED
                2 -> PlayState.PAUSED
                3 -> PlayState.PLAYING
                4 -> PlayState.FAST_FORWARDING
                5 -> PlayState.REWINDING
                6 -> PlayState.BUFFERING
                7 -> PlayState.ERROR
                8 -> PlayState.CONNECTING
                else -> PlayState.OTHER
            }
    }
}
