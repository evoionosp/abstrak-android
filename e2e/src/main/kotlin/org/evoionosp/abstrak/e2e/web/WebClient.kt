package org.evoionosp.abstrak.e2e.web

import com.google.gson.JsonParser
import com.microsoft.playwright.Browser
import com.microsoft.playwright.BrowserContext
import com.microsoft.playwright.BrowserType
import com.microsoft.playwright.Page
import com.microsoft.playwright.Playwright
import com.microsoft.playwright.options.AriaRole
import java.io.File
import java.net.Socket
import java.net.URI
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import org.evoionosp.abstrak.e2e.MultiDeviceConfig
import org.evoionosp.abstrak.e2e.device.Proc
import org.evoionosp.abstrak.e2e.report.EventKind
import org.evoionosp.abstrak.e2e.report.Timeline
import org.evoionosp.abstrak.e2e.report.TimelineEvent
import org.evoionosp.abstrak.e2e.server.Book

/**
 * The browser the PC listens in. By default a Playwright server runs in Docker (Linux Chrome, nothing installed
 * here); `local` launches the installed Chrome instead, and a `ws://` address connects to a server already running.
 */
class BrowserHost(
    private val config: MultiDeviceConfig,
) : AutoCloseable {
    private val playwright: Playwright = Playwright.create()
    private val browser: Browser = connect()

    private fun connect(): Browser =
        when {
            config.browser == "local" -> {
                playwright.chromium().launch(
                    BrowserType
                        .LaunchOptions()
                        .setChannel("chrome")
                        .setHeadless(true)
                        .setArgs(listOf("--autoplay-policy=no-user-gesture-required")),
                )
            }

            config.browser.startsWith("ws://") || config.browser.startsWith("wss://") -> {
                playwright.chromium().connect(config.browser)
            }

            else -> {
                startDockerServer()
                playwright.chromium().connect("ws://127.0.0.1:$DOCKER_PORT/")
            }
        }

    private fun startDockerServer() {
        val version = System.getProperty("e2e.playwrightVersion") ?: DEFAULT_PLAYWRIGHT_VERSION
        val running = Proc.run(listOf("docker", "ps", "-q", "--filter", "name=^$CONTAINER$"))
        if (running.stdout.isBlank()) {
            Proc.run(listOf("docker", "rm", "-f", CONTAINER))
            val started =
                Proc.run(
                    listOf(
                        "docker",
                        "run",
                        "-d",
                        "--name",
                        CONTAINER,
                        "-p",
                        "127.0.0.1:$DOCKER_PORT:3000",
                        "--init",
                        "--ipc=host",
                        "--add-host=host.docker.internal:host-gateway",
                        "mcr.microsoft.com/playwright:v$version-noble",
                        "/bin/sh",
                        "-c",
                        "npx -y playwright@$version run-server --port 3000 --host 0.0.0.0",
                    ),
                    timeout = 600.seconds,
                )
            check(started.ok) { "Couldn't start the browser container: ${started.stderr}" }
        }
        val start = TimeSource.Monotonic.markNow()
        while (start.elapsedNow() < 180.seconds) {
            val logs = Proc.run(listOf("docker", "logs", CONTAINER)).let { it.stdout + it.stderr }
            if (logs.contains("Listening on") &&
                runCatching { Socket("127.0.0.1", DOCKER_PORT).close() }.isSuccess
            ) {
                return
            }
            Thread.sleep(1000)
        }
        error("The Playwright server in Docker didn't come up; see `docker logs $CONTAINER`")
    }

    fun newClient(
        name: String,
        timeline: Timeline,
        artifactsDir: File,
    ): WebClient {
        val context = browser.newContext(Browser.NewContextOptions().setViewportSize(1440, 900))
        return WebClient(name, context, config.browserServerUrl, timeline, artifactsDir)
    }

    override fun close() {
        runCatching { browser.close() }
        runCatching { playwright.close() }
    }

    private companion object {
        const val CONTAINER = "abstrak-e2e-browser"
        const val DOCKER_PORT = 3010
        const val DEFAULT_PLAYWRIGHT_VERSION = "1.65.2"
    }
}

/** The Audiobookshelf web client in a browser tab, as the listener uses it on the PC. */
class WebClient(
    val name: String,
    private val context: BrowserContext,
    private val serverUrl: String,
    private val timeline: Timeline,
    private val artifactsDir: File,
) : AutoCloseable {
    private val page: Page = context.newPage()
    private var basePath = ""
    private var screenshotCount = 0

    init {
        page.onRequest { request ->
            val path = URI(request.url()).path
            if (path.contains("/api/session/") || path.contains("/play") || path.contains("/api/me/progress")) {
                val body = request.postData()?.let { " $it" }.orEmpty()
                timeline.add(
                    TimelineEvent(
                        System.currentTimeMillis(),
                        name,
                        EventKind.HTTP,
                        "${request.method()} ${shorten(path)}$body",
                    ),
                )
            }
        }
        page.onConsoleMessage { message ->
            if (message.text().contains("another session", ignoreCase = true) ||
                message.text().contains("Another session")
            ) {
                timeline.add(TimelineEvent(System.currentTimeMillis(), name, EventKind.APP, message.text().take(200)))
            }
        }
    }

    fun login(
        user: String,
        password: String,
    ) {
        timeline.action(name, "logs in to the web client as $user")
        page.navigate("$serverUrl/login")
        page.fill("input[name=username]", user)
        page.fill("input[name=password]", password)
        page.keyboard().press("Enter")
        page.waitForURL({ url -> !url.contains("/login") }, Page.WaitForURLOptions().setTimeout(20_000.0))
        basePath =
            URI(page.url())
                .path
                .substringBefore("/library")
                .substringBefore("/item")
                .trimEnd('/')
    }

    fun openBook(book: Book) {
        timeline.action(name, "opens \"${book.title}\" in the browser")
        page.navigate("$serverUrl$basePath/item/${book.id}")
        // a book without a cover also has its title in a hidden placeholder
        page.locator("text=${book.title} >> visible=true").first().waitFor(
            com.microsoft.playwright.Locator
                .WaitForOptions()
                .setTimeout(20_000.0),
        )
        page.waitForTimeout(1000.0)
    }

    /** The green Play button on the book's page, which opens a playback session at the server's place. */
    fun playFromBookPage() {
        timeline.action(name, "clicks Play on the book's page")
        // the page's own Play: its icon is a CSS glyph, and the cover and the player bar have Play buttons of their own
        page.locator("button:visible:text-is(\"Play\")").first().click()
        waitUntil("the browser to play", 30.seconds) { isPlaying() }
    }

    /** Play in the player bar at the bottom: the loaded session plays on from where it was. */
    fun play() {
        timeline.action(name, "clicks Play in the player bar")
        playerBar()
            .getByRole(
                AriaRole.BUTTON,
                com.microsoft.playwright.Locator
                    .GetByRoleOptions()
                    .setName("Play")
                    .setExact(true),
            ).click()
        waitUntil("the browser to play", 30.seconds) { isPlaying() }
    }

    fun pause() {
        timeline.action(name, "clicks Pause in the player bar")
        playerBar()
            .getByRole(
                AriaRole.BUTTON,
                com.microsoft.playwright.Locator
                    .GetByRoleOptions()
                    .setName("Pause")
                    .setExact(true),
            ).click()
        waitUntil("the browser to pause", 15.seconds) { !isPlaying() }
    }

    fun jumpBackward() {
        timeline.action(name, "clicks Jump Backward")
        playerBar()
            .getByRole(
                AriaRole.BUTTON,
                com.microsoft.playwright.Locator
                    .GetByRoleOptions()
                    .setName("Jump Backward - 10 seconds"),
            ).click()
    }

    /** Seeks the player bar to [seconds] in the book, as a click on its track bar does. */
    fun seekTo(seconds: Double) {
        timeline.action(name, "moves the player to %.1f s".format(seconds))
        page.evaluate("t => { ${FIND_HANDLER} if (ph) ph.seek(t) }", seconds)
    }

    fun markFinished() {
        timeline.action(name, "clicks Mark as Finished on the book's page")
        page.locator("button[aria-label='Mark as Finished']:visible").first().click()
        // the web client asks first
        page
            .locator(
                "button:visible",
            ).filter(
                com.microsoft.playwright.Locator
                    .FilterOptions()
                    .setHasText("Yes"),
            ).first()
            .click()
        page.waitForTimeout(1500.0)
    }

    fun closePlayer() {
        timeline.action(name, "closes the player bar")
        playerBar()
            .getByRole(
                AriaRole.BUTTON,
                com.microsoft.playwright.Locator
                    .GetByRoleOptions()
                    .setName("Close player"),
            ).click()
        page.waitForTimeout(1500.0)
    }

    /** The player bar at the bottom, where a loaded session's controls are (the cover has a Play of its own). */
    private fun playerBar() = page.locator("#mediaPlayerContainer")

    fun isPlaying(): Boolean = player()?.state == "PLAYING"

    /** Where the browser's player is in the book, in seconds; null with no player open. */
    fun currentTime(): Double? = player()?.currentTime

    data class PlayerState(
        val currentTime: Double,
        val state: String,
        val sessionId: String?,
    )

    fun player(): PlayerState? {
        val json =
            page.evaluate(
                "() => { $FIND_HANDLER return ph && ph.player ? JSON.stringify({t: ph.getCurrentTime(), s: ph.playerState, id: ph.currentSessionId}) : null }",
            ) as String? ?: return null
        val obj = JsonParser.parseString(json).asJsonObject
        return PlayerState(
            obj.get("t").asDouble,
            obj.get("s").asString,
            obj.get("id")?.takeUnless { it.isJsonNull }?.asString,
        )
    }

    /** The "Your Progress" card on the book's page. */
    fun progressCardText(): String? =
        runCatching {
            page
                .locator("text=Your Progress")
                .first()
                .locator("xpath=..")
                .innerText()
        }.getOrNull()

    fun reload() {
        timeline.action(name, "reloads the tab")
        page.reload()
        page.waitForTimeout(2000.0)
    }

    fun screenshot(label: String): File {
        screenshotCount++
        val file =
            File(
                artifactsDir,
                "%02d-%s.png".format(screenshotCount, label.replace(Regex("[^A-Za-z0-9]+"), "-").trim('-')),
            )
        runCatching { page.screenshot(Page.ScreenshotOptions().setPath(file.toPath())) }
        return file
    }

    fun wait(duration: Duration) = page.waitForTimeout(duration.inWholeMilliseconds.toDouble())

    private fun waitUntil(
        what: String,
        timeout: Duration,
        condition: () -> Boolean,
    ) {
        val start = TimeSource.Monotonic.markNow()
        while (start.elapsedNow() < timeout) {
            if (condition()) return
            page.waitForTimeout(300.0)
        }
        error("$name: timed out after $timeout waiting for $what")
    }

    private fun shorten(path: String): String =
        path.replace(Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")) {
            it.value.take(8)
        }

    override fun close() {
        runCatching { context.close() }
    }

    private companion object {
        /** Finds the web client's PlayerHandler in the Vue tree as `ph`. */
        const val FIND_HANDLER =
            "const find = vm => vm.playerHandler || vm.\$children.map(find).find(Boolean); const ph = find(window.\$nuxt.\$root);"
    }
}
