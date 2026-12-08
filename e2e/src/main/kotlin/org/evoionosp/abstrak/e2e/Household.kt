package org.evoionosp.abstrak.e2e

import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.evoionosp.abstrak.e2e.app.Phone
import org.evoionosp.abstrak.e2e.device.Adb
import org.evoionosp.abstrak.e2e.device.AndroidDevice
import org.evoionosp.abstrak.e2e.report.EventKind
import org.evoionosp.abstrak.e2e.report.Findings
import org.evoionosp.abstrak.e2e.report.ReportWriter
import org.evoionosp.abstrak.e2e.report.Timeline
import org.evoionosp.abstrak.e2e.report.TimelineEvent
import org.evoionosp.abstrak.e2e.server.AbsServer
import org.evoionosp.abstrak.e2e.server.Book
import org.evoionosp.abstrak.e2e.server.ServerProgress
import org.evoionosp.abstrak.e2e.web.BrowserHost
import org.evoionosp.abstrak.e2e.web.WebClient

/**
 * One listener's devices, set up once per run: a main phone, a work phone and a bedside phone running Abstrak, a PC
 * with the Audiobookshelf web client, and the server they share.
 */
class Household private constructor(
    val config: MultiDeviceConfig,
    val server: AbsServer,
    val phones: List<Phone>,
) : AutoCloseable {
    val mainPhone: Phone get() = phones[0]
    val workPhone: Phone get() = phones[1]
    val bedsidePhone: Phone get() = phones[2]

    private var browserHost: BrowserHost? = null

    fun browser(): BrowserHost = browserHost ?: BrowserHost(config).also { browserHost = it }

    override fun close() {
        phones.forEach { runCatching { it.stopCapture() } }
        browserHost?.close()
    }

    companion object {
        private val names = listOf("Main phone", "Work phone", "Bedside phone")

        @Volatile private var instance: Household? = null

        /** The run's household, set up on first use. */
        @Synchronized
        fun get(): Household =
            instance ?: create().also { household ->
                instance = household
                Runtime.getRuntime().addShutdownHook(thread(start = false) { household.close() })
            }

        private fun create(): Household {
            val config = MultiDeviceConfig.load()
            config.reportDir.mkdirs()
            println("Multi-device run: report in ${config.reportDir}")
            val server = AbsServer(config.serverUrl, config.user, config.password)
            runCatching { server.login() }.onFailure { failure ->
                // the listener's account is created by the admin's on first use
                val adminPassword =
                    config.adminPassword ?: throw IllegalStateException(
                        "Couldn't sign in as the listener; to create its account, set e2e.adminPassword",
                        failure,
                    )
                AbsServer(config.serverUrl, config.adminUser, adminPassword).ensureUser(config.user, config.password)
                server.login()
            }
            val adb = Adb(config.adb)
            // a run resets the app and changes the device's settings, so a phone of the user's own is never picked
            val serials = config.deviceSerials.ifEmpty { adb.devices().filter { it.startsWith("emulator-") }.sorted() }
            check(serials.size >= names.size) {
                "Need ${names.size} devices, adb lists ${serials.size} emulators: $serials (set -Pe2e.devices)"
            }
            val phones =
                serials.take(names.size).mapIndexed {
                    index,
                    serial,
                    ->
                    Phone(names[index], AndroidDevice(serial, adb), config)
                }
            runBlocking {
                phones
                    .map { phone ->
                        async(Dispatchers.IO) {
                            phone.device.keepAwake()
                            config.apk?.let { apk ->
                                println("Installing ${apk.name} on $phone")
                                phone.install(apk)
                            }
                        }
                    }.awaitAll()
            }
            phones.forEach { println("  ${it.name}: ${it.device.serial}, ${it.device.model}, API ${it.device.sdk}") }
            return Household(config, server, phones)
        }
    }
}

/** Polls the server's record of the books a scenario watches and writes each change to the timeline. */
class ServerWatcher(
    private val server: AbsServer,
    private val timeline: Timeline,
) : AutoCloseable {
    data class Sample(
        val atMillis: Long,
        val bookId: String,
        val progress: ServerProgress?,
    )

    private val books = CopyOnWriteArrayList<Book>()
    private val history = CopyOnWriteArrayList<Sample>()

    @Volatile private var running = true
    private val poller =
        thread(isDaemon = true, name = "server-watcher") {
            val last = HashMap<String, ServerProgress?>()
            while (running) {
                for (book in books) {
                    val progress = runCatching { server.progress(book.id) }.getOrElse { continue }
                    val previous = last[book.id]
                    if (!last.containsKey(book.id) || changed(previous, progress)) {
                        last[book.id] = progress
                        val now = System.currentTimeMillis()
                        history += Sample(now, book.id, progress)
                        timeline.add(TimelineEvent(now, "Server", EventKind.SERVER, describe(book, progress)))
                    }
                }
                Thread.sleep(POLL_MILLIS)
            }
        }

    fun watch(book: Book) {
        if (books.none { it.id == book.id }) books += book
    }

    fun history(book: Book): List<Sample> = history.filter { it.bookId == book.id }

    private fun changed(
        a: ServerProgress?,
        b: ServerProgress?,
    ): Boolean =
        (a == null) != (b == null) ||
            (
                a != null && b != null &&
                    (a.lastUpdate != b.lastUpdate || a.isFinished != b.isFinished || a.currentTime != b.currentTime)
            )

    private fun describe(
        book: Book,
        progress: ServerProgress?,
    ): String =
        if (progress == null) {
            "no progress for \"${book.title}\""
        } else {
            val finished = if (progress.isFinished) ", finished" else ""
            "\"${book.title}\" at ${Phone.fmt(
                progress.currentTime,
            )}$finished (lastUpdate ${Timeline.clock(progress.lastUpdate)})"
        }

    override fun close() {
        running = false
        poller.join(2000)
    }

    private companion object {
        const val POLL_MILLIS = 700L
    }
}

/**
 * One story told across the household's devices: it starts the devices from a known state, records every step,
 * what each device and the server did, and what the scenario found, and writes it all to a report.
 */
class Scenario(
    val household: Household,
    val title: String,
    val story: String,
) : AutoCloseable {
    val timeline = Timeline()
    val findings = Findings(timeline)
    val dir: File = File(household.config.reportDir, title.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-'))
    val server: AbsServer get() = household.server
    val watcher = ServerWatcher(household.server, timeline)
    private val webClients = mutableListOf<WebClient>()
    private val startedAt = System.currentTimeMillis()

    val mainPhone: Phone get() = household.mainPhone
    val workPhone: Phone get() = household.workPhone
    val bedsidePhone: Phone get() = household.bedsidePhone

    init {
        dir.mkdirs()
        household.phones.forEach { it.timeline = timeline }
        println("\n=== $title ===\n$story\n")
    }

    /** The book titled [title] (unique on the server), its tracks and chapters. */
    fun book(title: String): Book {
        val books = server.findBooks(title)
        check(books.size == 1) { "Expected one book titled \"$title\", the server has ${books.size}" }
        return books.single()
    }

    /**
     * Starts the scenario from scratch: no progress or bookmarks for [book] on the server, and on each of [phones]
     * the app freshly installed and signed in, at Home.
     */
    fun freshStart(
        book: Book,
        phones: List<Phone>,
    ) {
        timeline.step(
            "Fresh start: no progress for \"${book.title}\"; ${phones.joinToString { it.name }} signed in from scratch",
        )
        server.deleteProgress(book.id)
        server.deleteBookmarks(book.id)
        watcher.watch(book)
        runBlocking {
            phones
                .map { phone ->
                    async(Dispatchers.IO) {
                        phone.resetApp()
                        phone.startCapture(File(dir, phone.name.replace(' ', '-')))
                        phone.signIn(household.config.deviceServerUrl, household.config.user, household.config.password)
                    }
                }.awaitAll()
        }
    }

    /** The PC: a browser tab with the web client, logged in as the listener. */
    fun pc(name: String = "PC browser"): WebClient {
        val client = household.browser().newClient(name, timeline, File(dir, name.replace(' ', '-')))
        webClients += client
        client.login(household.config.user, household.config.password)
        return client
    }

    fun step(
        text: String,
        block: () -> Unit,
    ) {
        timeline.step(text)
        block()
    }

    /** Waits as the listener would, listening or doing something else. */
    fun pass(
        duration: Duration,
        why: String,
    ) {
        timeline.observe("", "$why (${duration.inWholeSeconds} s)")
        Thread.sleep(duration.inWholeMilliseconds)
    }

    fun serverProgress(book: Book): ServerProgress? = server.progress(book.id)

    /** Waits until the server's record satisfies [condition], returning it, or the last one read after [timeout]. */
    fun awaitServer(
        book: Book,
        timeout: Duration = 20.seconds,
        condition: (ServerProgress?) -> Boolean,
    ): ServerProgress? {
        val deadline = System.currentTimeMillis() + timeout.inWholeMilliseconds
        var last = serverProgress(book)
        while (System.currentTimeMillis() < deadline) {
            if (condition(last)) return last
            Thread.sleep(500)
            last = serverProgress(book)
        }
        return last
    }

    /** Records a BUG when [actual] isn't within [tolerance] seconds of [expected]. */
    fun expectNear(
        what: String,
        actual: Double?,
        expected: Double,
        tolerance: Double,
        context: String = "",
    ): Boolean {
        val ok = actual != null && kotlin.math.abs(actual - expected) <= tolerance
        val detail = "expected ${Phone.fmt(
            expected,
        )} ± ${tolerance.toInt()} s, was ${actual?.let(Phone::fmt) ?: "nothing"}"
        if (ok) timeline.observe("check", "OK: $what ($detail)") else findings.bug(what, "$detail. $context".trim())
        return ok
    }

    override fun close() {
        watcher.close()
        household.phones.forEach { runCatching { it.stopCapture() } }
        webClients.forEach { it.close() }
        ReportWriter.write(this, startedAt)
    }

    /** Fails the scenario when it found a BUG; annoyances and notes stay in the report. */
    fun assertNoBugs() {
        val bugs = findings.all.filter { it.severity == org.evoionosp.abstrak.e2e.report.Severity.BUG }
        if (bugs.isNotEmpty()) {
            throw AssertionError(
                "\"$title\" found ${bugs.size} bug(s):\n" + bugs.joinToString("\n") { "- ${it.title}: ${it.details}" } +
                    "\nReport: ${File(dir, "report.md")}",
            )
        }
    }
}

/** Runs a scenario: sets it up, runs [block], writes its report and fails on its bugs. */
fun scenario(
    title: String,
    story: String,
    block: Scenario.() -> Unit,
) {
    val household = Household.get()
    val scenario = Scenario(household, title, story)
    var failure: Throwable? = null
    try {
        scenario.block()
    } catch (e: Throwable) {
        failure = e
        scenario.timeline.add(
            TimelineEvent(System.currentTimeMillis(), "harness", EventKind.FINDING, "Scenario stopped: ${e.message}"),
        )
        household.phones.forEach { runCatching { it.screenshot("failure") } }
    } finally {
        scenario.close()
    }
    failure?.let { throw it }
    scenario.assertNoBugs()
}
