package org.evoionosp.abstrak.e2e.app

import java.io.File
import java.net.URI
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import org.evoionosp.abstrak.e2e.MultiDeviceConfig
import org.evoionosp.abstrak.e2e.device.AndroidDevice
import org.evoionosp.abstrak.e2e.device.MediaSessionState
import org.evoionosp.abstrak.e2e.device.PlayState
import org.evoionosp.abstrak.e2e.device.UiNode
import org.evoionosp.abstrak.e2e.device.UiTree
import org.evoionosp.abstrak.e2e.report.Timeline
import org.evoionosp.abstrak.e2e.server.Book

/** Where a phone's player is in a book, as its media session says (what the lock screen, a car or a watch see). */
data class PhonePlayback(
    val state: PlayState,
    val bookSeconds: Double,
    val trackIndex: Int,
    val description: String,
) {
    val isPlaying: Boolean get() = state == PlayState.PLAYING || state == PlayState.BUFFERING

    override fun toString(): String = "${state.name.lowercase()} at ${Phone.fmt(bookSeconds)}"
}

/** What the app keeps on the device for a book: its progress record and its queued save, if any. */
data class DeviceRecord(
    val progressSeconds: Double?,
    val progressFinished: Boolean?,
    val progressLastUpdate: Long?,
    val queuedSeconds: Double?,
    val queuedAt: Long?,
)

/** What Book Details shows of a book's place. */
data class BookDetailsState(
    val mainButton: String,
    val progressLine: String?,
    val timeLeft: String?,
    val texts: List<String>,
)

/**
 * The Abstrak app on one phone, driven the way a listener drives it: through the screen, the media buttons a
 * headset or the lock screen sends, and the phone's network and process lifecycle.
 */
class Phone(
    val name: String,
    val device: AndroidDevice,
    private val config: MultiDeviceConfig,
) {
    private val pkg = config.packageName
    var timeline: Timeline = Timeline()
    var artifactsDir: File = File(config.reportDir, name.replace(' ', '-'))
    private var logcat: Process? = null
    private var logcatFile: File? = null
    private var screenshotCount = 0

    /** This machine's clock minus the phone's, measured as the scenario's log starts. */
    var clockOffsetMillis: Long = 0
        private set

    private val launcherActivity: String by lazy {
        device
            .shell(
                "cmd package resolve-activity --brief -c android.intent.category.LAUNCHER $pkg",
                "find the app's launcher activity",
            ).lines()
            .last { it.contains('/') }
            .trim()
    }

    private val appUid: Int by lazy {
        Regex("uid:(\\d+)")
            .find(device.shell("pm list packages -U $pkg", "find the app's user id for its logs"))
            ?.groupValues
            ?.get(1)
            ?.toInt() ?: error("$name: $pkg isn't installed")
    }

    override fun toString(): String = "$name (${device.serial}, Android API ${device.sdk})"

    // ---- setup -------------------------------------------------------------------------------------------------

    fun install(apk: File) {
        val result =
            device.adb(
                "install the build under test",
                "install",
                "-r",
                "-d",
                "-g",
                apk.absolutePath,
                timeout = 300.seconds,
            )
        if (!result.ok || !result.stdout.contains("Success")) {
            // a debug build signed with another key can't update in place
            device.adb("remove a build signed with another key", "uninstall", pkg)
            val retry =
                device.adb(
                    "install the build under test",
                    "install",
                    "-r",
                    "-d",
                    "-g",
                    apk.absolutePath,
                    timeout = 300.seconds,
                )
            check(retry.stdout.contains("Success")) { "$name: install failed: ${retry.stdout} ${retry.stderr}" }
        }
    }

    /** Back to a phone as it is after installing the app: no data, network on, awake. */
    fun resetApp() {
        stopCapture()
        device.keepAwake()
        device.networkDelay(0)
        device.ensureValidatedNetwork()
        device.shell("am force-stop $pkg; pm clear $pkg", "start the app from scratch for a reproducible scenario")
        for (permission in listOf("android.permission.POST_NOTIFICATIONS", "android.permission.ACCESS_LOCAL_NETWORK")) {
            device.shellResult(
                "pm grant $pkg $permission",
                "grant the permissions a listener would grant at first launch",
            )
        }
        device.key("KEYCODE_HOME")
    }

    fun startCapture(dir: File) {
        stopCapture()
        artifactsDir = dir
        dir.mkdirs()
        device.shellResult("logcat -c", "start this scenario's log from empty")
        clockOffsetMillis = device.clockOffsetMillis()
        val file = File(dir, "logcat.txt")
        logcatFile = file
        logcat =
            device.spawn(
                "record the app's log for the scenario report",
                listOf("logcat", "-v", "threadtime", "-v", "epoch", "--uid=$appUid"),
                file,
            )
    }

    /** Stops the log and hands its app events and HTTP calls to the timeline. */
    fun stopCapture() {
        val process = logcat ?: return
        Thread.sleep(500)
        process.destroy()
        logcat = null
        logcatFile?.let { file ->
            timeline.observe(
                name,
                "clock is ${-clockOffsetMillis} ms off this machine's; its log times are shifted to match",
            )
            AppLog.parse(file, name, clockOffsetMillis).forEach(timeline::add)
        }
    }

    /** The app's log so far in this scenario. */
    fun appLog(): List<AppLog.Line> = logcatFile?.let { AppLog.lines(it, clockOffsetMillis) }.orEmpty()

    // ---- lifecycle ---------------------------------------------------------------------------------------------

    fun launch() {
        device.shell("am start -n $launcherActivity", "open the app as from the launcher")
    }

    /** The listener leaves the app (home button); it keeps running in the background. */
    fun background() {
        timeline.action(name, "leaves the app (home button)")
        device.key("KEYCODE_HOME")
    }

    /** The listener comes back to the app from the launcher. */
    fun foreground() {
        timeline.action(name, "opens the app again")
        launch()
        Thread.sleep(1500)
    }

    /** The system kills the app's process, as it does to free memory; no force-stop, so its scheduled work stays. */
    fun killProcess() {
        val pid = device.shellResult("pidof $pkg", "find the app's process").stdout.trim()
        timeline.action(name, "the system kills the app's process ($pid)")
        if (pid.isNotEmpty()) {
            device.shellResult(
                "run-as $pkg kill -9 $pid",
                "kill the app's process as the system would",
            )
        }
        device.waitFor("the app's process to die", 10.seconds) { !isRunning() }
    }

    /** Slows the phone's connection to the server: every packet [millis] late. */
    fun slowNetwork(millis: Int) {
        timeline.action(
            name,
            if (millis >
                0
            ) {
                "its connection to the server becomes slow ($millis ms each way)"
            } else {
                "its connection is fast again"
            },
        )
        device.networkDelay(millis)
    }

    fun isRunning(): Boolean = device.shellResult("pidof $pkg", "check whether the app runs").stdout.isNotBlank()

    fun airplaneMode(on: Boolean) {
        timeline.action(
            name,
            if (on) "turns airplane mode on (no network)" else "turns airplane mode off (network back)",
        )
        device.airplaneMode(on)
    }

    // ---- sign-in -----------------------------------------------------------------------------------------------

    fun signIn(
        serverUrl: String,
        user: String,
        password: String,
    ) {
        timeline.action(name, "signs in as $user")
        launch()
        val start =
            device.waitForUi("the sign-in screen or Home", 45.seconds) {
                it.has("Connect to Server") || it.field("Username") != null || isHome(it)
            }
        if (isHome(start)) return
        val uri = URI(serverUrl)
        if (start.has("Connect to Server")) {
            device.tap(
                start.text(if (uri.scheme == "http") "HTTP://" else "HTTPS://") ?: error("$name: no scheme choice"),
            )
            typeInto("the Server URL field", uri.authority + uri.path) { it.field("Server URL") }
            device.tap(device.ui().text("Connect") ?: error("$name: no Connect button"))
        }
        device.waitForUi("the login form", 30.seconds) { it.field("Username") != null }
        typeInto("the Username field", user) { it.field("Username") }
        device.key("KEYCODE_ENTER")
        Thread.sleep(400)
        device.text(password)
        device.key("KEYCODE_ENTER")
        device.waitForUi("Home after signing in", 45.seconds) { isHome(it) }
    }

    /**
     * Taps the field [find] finds and types [value] into it, checking the text landed: keystrokes sent before the field
     * has focus, or while the keyboard is still connecting, are lost on a busy emulator.
     */
    private fun typeInto(
        what: String,
        value: String,
        find: (UiTree) -> UiNode?,
    ) {
        repeat(TYPING_ATTEMPTS) { attempt ->
            val tree = device.ui()
            val field = find(tree) ?: error("$name: no $what on screen: ${tree.texts()}")
            device.tap(field)
            device.becomes(3.seconds) { find(device.ui())?.focused == true }
            device.clearFocusedField()
            device.text(value)
            if (device.becomes(3.seconds) { find(device.ui())?.allText?.contains(value) == true }) return
            timeline.observe(name, "$what didn't take \"$value\" (attempt ${attempt + 1})")
        }
        error("$name: couldn't type \"$value\" into $what")
    }

    private fun isHome(tree: UiTree): Boolean =
        tree.nodes.any { it.text.startsWith("Hi, ") } && bottomTab(tree, "Home") != null

    // ---- navigation --------------------------------------------------------------------------------------------

    private fun bottomTab(
        tree: UiTree,
        label: String,
    ): UiNode? {
        val height = tree.roots.maxOfOrNull { it.bounds.bottom } ?: return null
        return tree.find { it.text == label && it.bounds.top > height * 0.85 }
    }

    /** Opens a bottom tab, going back first from a page that hides the tabs (Book Details, Now Playing). */
    fun openTab(label: String) {
        timeline.action(name, "opens the $label tab")
        repeat(MAX_BACKS) {
            val tree = device.ui()
            bottomTab(tree, label)?.let { tab ->
                device.tap(tab)
                Thread.sleep(800)
                return
            }
            if (isNowPlayingOpen(tree)) device.tap(tree.desc("Close")!!) else device.key("KEYCODE_BACK")
            Thread.sleep(700)
        }
        error("$name: couldn't get to the $label tab; on screen: ${device.ui().texts().take(30)}")
    }

    /** Finds the book with Search and opens its Book Details. */
    fun openBook(book: Book) {
        closeNowPlayingIfOpen()
        openTab("Search")
        timeline.action(name, "searches for \"${book.title}\" and opens it")
        device.waitForUi("the search field", 15.seconds) { tree -> tree.nodes.any { it.isEditText } }
        typeInto("the search field", searchTerm(book.title)) { tree -> tree.nodes.firstOrNull { it.isEditText } }
        val results =
            device.waitForUi("\"${book.title}\" in the search results", 20.seconds) { tree ->
                resultFor(tree, book) != null
            }
        device.tap(resultFor(results, book)!!)
        waitForBookDetails(book)
    }

    /** The app searches titles by substring; `input text` types ASCII only. */
    private fun searchTerm(title: String): String =
        if (title.all { it.code < ASCII_LIMIT }) {
            title
        } else {
            title.split(' ').filter { word -> word.all { it.code < ASCII_LIMIT } }.maxBy { it.length }
        }

    private fun resultFor(
        tree: UiTree,
        book: Book,
    ): UiNode? {
        val field = tree.nodes.firstOrNull { it.isEditText } ?: return null
        return tree.find { it.text == book.title && it.bounds.top > field.bounds.bottom }
    }

    fun waitForBookDetails(book: Book): UiTree =
        device.waitForUi("Book Details of \"${book.title}\"", 20.seconds) { tree ->
            tree.has(book.title) && (tree.has("Mark finished") || tree.has("Mark not finished")) &&
                mainButton(tree) != null
        }

    private fun mainButton(tree: UiTree): UiNode? {
        val width = tree.roots.maxOfOrNull { it.bounds.right } ?: return null
        return tree.find { node ->
            (
                node.text == "Play" || node.text == "Pause" || node.text.startsWith("Continue") ||
                    node.text == "Listen again"
            ) &&
                node.clickTarget.bounds.width > width / 2
        }
    }

    fun bookDetails(book: Book): BookDetailsState {
        val tree = waitForBookDetails(book)
        val texts = tree.texts()
        return BookDetailsState(
            mainButton = mainButton(tree)!!.text,
            progressLine =
                texts.firstOrNull {
                    (it.contains("Chapter ") && it.contains(" of ")) ||
                        it.startsWith("Finished")
                },
            timeLeft = texts.firstOrNull { it.endsWith(" left") },
            texts = texts,
        )
    }

    /** Taps Book Details' main button: Play, Continue, Pause or Listen again. */
    fun tapMainButton(book: Book): String {
        val tree = waitForBookDetails(book)
        val button = mainButton(tree)!!
        timeline.action(name, "taps \"${button.text}\" in Book Details")
        device.tap(button)
        return button.text
    }

    fun tapInBookDetails(
        book: Book,
        label: String,
    ) {
        val tree = waitForBookDetails(book)
        timeline.action(name, "taps \"$label\" in Book Details")
        device.tap(tree.text(label) ?: error("$name: no \"$label\" in Book Details: ${tree.texts()}"))
    }

    /** Taps Download in the book's page. */
    fun startDownload(book: Book) {
        val tree = waitForBookDetails(book)
        timeline.action(name, "downloads the book")
        device.tap(tree.desc("Download book") ?: error("$name: no Download button"))
    }

    /** Downloads the whole book from Book Details and waits until every track is on the device. */
    fun downloadBook(
        book: Book,
        timeout: Duration = 180.seconds,
    ) {
        startDownload(book)
        device.waitFor("the download of \"${book.title}\"", timeout, 2.seconds) {
            downloadedTracks(book) >= book.tracks.size
        }
        timeline.observe(name, "all ${book.tracks.size} tracks downloaded")
    }

    fun downloadedTracks(book: Book): Int =
        query("select count(*) from track_downloads where audiobookId='${book.id}' and status='COMPLETED'")
            .firstOrNull()
            ?.firstOrNull()
            ?.toIntOrNull() ?: 0

    fun isNowPlayingOpen(tree: UiTree = device.ui()): Boolean = tree.has("Now Playing") && tree.desc("Close") != null

    fun openNowPlaying(book: Book) {
        if (isNowPlayingOpen()) return
        val tree = device.waitForUi("the mini player", 15.seconds) { miniPlayer(it, book) != null }
        timeline.action(name, "opens Now Playing from the mini player")
        device.tap(miniPlayer(tree, book)!!)
        device.waitForUi("Now Playing", 10.seconds) { isNowPlayingOpen(it) }
    }

    fun closeNowPlayingIfOpen() {
        val tree = device.ui()
        if (!isNowPlayingOpen(tree)) return
        device.tap(tree.desc("Close")!!)
        Thread.sleep(600)
    }

    private fun miniPlayer(
        tree: UiTree,
        book: Book,
    ): UiNode? = tree.find { it.text.startsWith("${book.title} - ") }

    fun miniPlayerShows(book: Book): Boolean = miniPlayer(device.ui(), book) != null

    /** Taps a player control by its label, in Now Playing when open, else in the mini player. */
    fun tapControl(label: String) {
        val tree =
            device.waitForUi(
                "the \"$label\" control",
                10.seconds,
            ) { tree -> tree.nodes.any { it.desc == label } }
        val node = tree.findAll { it.desc == label }.maxBy { it.bounds.width * it.bounds.height }
        timeline.action(name, "taps \"$label\"")
        device.tap(node)
    }

    /** A media button press from outside the app: the lock screen, the notification, a headset or a car. */
    fun mediaButton(action: String) {
        timeline.action(name, "presses $action on the lock screen / headset")
        device.mediaButton(action)
    }

    // ---- what the phone shows and keeps ------------------------------------------------------------------------

    fun mediaSession(): MediaSessionState? = device.mediaSession(pkg)

    fun playback(book: Book): PhonePlayback? {
        val session = mediaSession() ?: return null
        if (session.state == PlayState.NONE || session.state == PlayState.STOPPED) return null
        if (session.queueSize != null && session.queueSize != book.tracks.size) return null
        return PhonePlayback(
            session.state,
            book.bookSeconds(session.activeItemIndex, session.positionNowMs),
            session.activeItemIndex,
            session.description,
        )
    }

    fun waitForPlayback(
        book: Book,
        what: String,
        timeout: Duration = 30.seconds,
        condition: (PhonePlayback) -> Boolean,
    ): PhonePlayback {
        val start = TimeSource.Monotonic.markNow()
        var last: PhonePlayback? = null
        while (start.elapsedNow() < timeout) {
            val now = playback(book)
            if (now != null && condition(now)) return now
            last = now
            Thread.sleep(500)
        }
        error("$name: timed out after $timeout waiting for $what; player: ${last ?: "nothing loaded"}")
    }

    fun waitUntilPlaying(
        book: Book,
        timeout: Duration = 30.seconds,
    ): PhonePlayback = waitForPlayback(book, "\"${book.title}\" to play", timeout) { it.state == PlayState.PLAYING }

    fun waitUntilPaused(
        book: Book,
        timeout: Duration = 15.seconds,
    ): PhonePlayback = waitForPlayback(book, "\"${book.title}\" to pause", timeout) { it.state == PlayState.PAUSED }

    /** The app's own records of [book] in its database. */
    fun record(book: Book): DeviceRecord {
        val progress =
            query(
                "select currentTimeSeconds, isFinished, lastUpdateMillis from book_progress where audiobookId='${book.id}'",
            ).firstOrNull()
        val queued =
            query(
                "select currentTimeSeconds, savedAtMillis from pending_progress where audiobookId='${book.id}'",
            ).firstOrNull()
        return DeviceRecord(
            progressSeconds = progress?.getOrNull(0)?.toDoubleOrNull(),
            progressFinished = progress?.getOrNull(1)?.let { it == "1" },
            progressLastUpdate = progress?.getOrNull(2)?.toLongOrNull(),
            queuedSeconds = queued?.getOrNull(0)?.toDoubleOrNull(),
            queuedAt = queued?.getOrNull(1)?.toLongOrNull(),
        )
    }

    /** Runs [sql] on a copy of the app's database (Room, with its write-ahead log); empty when sqlite3 is missing. */
    fun query(sql: String): List<List<String>> {
        val dir = File(artifactsDir, "db").apply { mkdirs() }
        val db = File(dir, "abstrak.db")
        for (suffix in listOf("", "-wal")) {
            val target = File(dir, "abstrak.db$suffix")
            target.delete()
            val bytes =
                runCatching {
                    device.bytes(
                        "copy the app's database to check what it recorded",
                        "exec-out",
                        "run-as",
                        pkg,
                        "cat",
                        "databases/abstrak.db$suffix",
                    )
                }.getOrNull() ?: continue
            target.writeBytes(bytes)
        }
        File(dir, "abstrak.db-shm").delete()
        if (!db.isFile || db.length() == 0L) return emptyList()
        val result =
            runCatching {
                org.evoionosp.abstrak.e2e.device.Proc
                    .run(listOf("sqlite3", "-separator", "|", db.absolutePath, sql))
            }.getOrNull()
        if (result == null || !result.ok) return emptyList()
        return result.stdout
            .lines()
            .filter { it.isNotBlank() }
            .map { it.split('|') }
    }

    fun screenTexts(): List<String> = device.ui().texts()

    fun screenshot(label: String): File {
        screenshotCount++
        val file =
            File(
                artifactsDir,
                "%02d-%s.png".format(screenshotCount, label.replace(Regex("[^A-Za-z0-9]+"), "-").trim('-')),
            )
        runCatching { device.screenshot(file) }
        return file
    }

    companion object {
        private const val ASCII_LIMIT = 128
        private const val MAX_BACKS = 4
        private const val TYPING_ATTEMPTS = 3

        fun fmt(seconds: Double): String {
            val total = seconds.toLong()
            return "%d:%02d:%02d (%.1f s)".format(total / 3600, (total % 3600) / 60, total % 60, seconds)
        }
    }
}
