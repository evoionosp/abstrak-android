package org.evoionosp.abstrak.e2e.scenarios

import kotlin.time.Duration.Companion.seconds
import org.evoionosp.abstrak.e2e.app.Phone
import org.evoionosp.abstrak.e2e.scenario
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

/** The listener's PC: the Audiobookshelf web client in a browser, next to the phones. */
@Tag("browser")
class BrowserScenarios {
    @Test
    fun `phone to PC browser and back`() =
        scenario(
            "Commute on the phone, evening on the PC",
            "The listener listens on the main phone on the way home, continues in the browser on the PC in the evening, " +
                "and the next morning presses Play on the main phone, which still shows the book in its mini player.",
        ) {
            val book = book("The Greek View of Life")
            freshStart(book, listOf(mainPhone))

            step("Main phone: listen on the way home, pause, leave the app on Home") { startListening(mainPhone, book) }
            listen(mainPhone, 25.seconds)
            val commute = pauseInApp(mainPhone, book).bookSeconds
            val mainPausedAt = System.currentTimeMillis()
            mainPhone.openTab("Home")
            mainPhone.background()

            val pc = pc()
            step("PC: open the book in the browser and press Play") {
                pc.openBook(book)
                pc.playFromBookPage()
            }
            val browserStart = pc.currentTime()
            expectNear("The browser starts where the phone paused", browserStart, commute, tolerance = 3.0)
            pc.wait(35.seconds)
            pc.pause()
            val browserPaused = pc.currentTime()!!
            timeline.observe(pc.name, "paused at ${Phone.fmt(browserPaused)}")
            pc.wait(3.seconds)
            val serverAfterBrowser = serverProgress(book)!!.currentTime
            if (browserPaused - serverAfterBrowser > 2) {
                findings.info(
                    "The web client doesn't save its place on pause",
                    "The browser paused at ${Phone.fmt(browserPaused)} but the server keeps ${Phone.fmt(serverAfterBrowser)}: " +
                        "the web client syncs after 20 s of listening, then every 10 s, and not on pause. The last " +
                        "${"%.0f".format(browserPaused - serverAfterBrowser)} s listened in the browser are lost to the other devices.",
                )
            }
            passSince(mainPausedAt, 65.seconds, "the night passes")

            step("Main phone: open the app the next morning") { mainPhone.foreground() }
            pass(4.seconds, "the app settles")
            val shown = observePlayer(mainPhone, book, "paused player")
            expectNear("The main phone's paused player moves to the PC's place", shown?.bookSeconds, serverAfterBrowser, tolerance = 2.0)
            step("Main phone: press Play in the mini player") { mainPhone.tapControl("Play") }
            val resumed = mainPhone.waitUntilPlaying(book)
            expectNear("The main phone continues from the PC's place", resumed.bookSeconds, serverAfterBrowser, tolerance = 3.0)
            listen(mainPhone, 3.seconds)
            pauseInApp(mainPhone, book)
        }

    @Test
    fun `a browser tab left open doesn't undo the phone's listening`() =
        scenario(
            "A browser tab left open",
            "The listener paused the book in the browser on the PC and left the tab open. The next day they listen on " +
                "the main phone. Back at the PC in the evening, they press Play in that same tab.",
        ) {
            val book = book("An Essay on the Principle of Population")
            freshStart(book, listOf(mainPhone))
            val pc = pc()
            step("PC: listen in the browser, pause, leave the tab open") {
                pc.openBook(book)
                pc.playFromBookPage()
            }
            pc.wait(25.seconds)
            pc.pause()
            val browserPaused = pc.currentTime()!!
            timeline.observe(pc.name, "paused at ${Phone.fmt(browserPaused)} and left open")
            pc.wait(2.seconds)

            step("Main phone: continue and listen further, pause, leave the app") { startListening(mainPhone, book) }
            listen(mainPhone, 40.seconds)
            val phone = pauseInApp(mainPhone, book).bookSeconds
            mainPhone.openTab("Home")
            mainPhone.background()
            expectServerNear("The server has the phone's place", book, phone, tolerance = 2.0)

            step("PC: press Play in the tab left open") { pc.play() }
            val browserResumed = pc.currentTime()
            timeline.observe(pc.name, "plays from ${browserResumed?.let(Phone::fmt)}")
            pc.wait(25.seconds)
            pc.pause()
            pc.wait(2.seconds)
            val server = serverProgress(book)!!.currentTime
            if (server < phone - 2) {
                findings.annoyance(
                    "A browser tab left open takes the book back to where it was in the tab",
                    "The phone had listened up to ${Phone.fmt(phone)}. Play in the tab left open resumed from the tab's own " +
                        "${browserResumed?.let(Phone::fmt)} and its syncs put the server back to ${Phone.fmt(server)}. " +
                        "Audiobookshelf's web client keeps its session's place and doesn't follow other devices (it only " +
                        "shows a toast when another *session* updates progress, which the app never opens).",
                )
            }
            step("Main phone: open the app again") { mainPhone.foreground() }
            pass(4.seconds, "the app settles")
            val shown = observePlayer(mainPhone, book, "paused player")
            if (shown != null && shown.bookSeconds < phone - 2) {
                findings.annoyance(
                    "The phone follows the older place the browser saved later",
                    "The paused main phone moved from its own ${Phone.fmt(phone)} back to ${Phone.fmt(shown.bookSeconds)} " +
                        "because the browser's record is newer, with only a passing snackbar; listening done on the phone is " +
                        "lost from every device. A record that is newer but behind could be offered (as OfferBehind does while " +
                        "playing) rather than moving a paused book.",
                )
            }
        }

    @Test
    fun `marked finished on the PC shows finished on the phone`() =
        scenario(
            "Marked finished on the PC",
            "The listener finishes the last chapter on the PC and marks the book finished in the browser. The main " +
                "phone still had the book paused mid-way in its mini player.",
        ) {
            val book = book("Short Mystery and Suspense Collection 010")
            freshStart(book, listOf(mainPhone))
            step("Main phone: listen, pause, leave the app") { startListening(mainPhone, book) }
            listen(mainPhone, 25.seconds)
            pauseInApp(mainPhone, book)
            mainPhone.closeNowPlayingIfOpen()
            mainPhone.background()

            val pc = pc()
            step("PC: mark the book finished") {
                pc.openBook(book)
                pc.markFinished()
            }
            val finished = awaitServer(book) { it?.isFinished == true }
            findings.expect(finished?.isFinished == true, "The browser's Mark as Finished reaches the server") { "server: $finished" }

            step("Main phone: open the app, open the book") {
                mainPhone.foreground()
                pass(3.seconds, "the app settles")
                mainPhone.openBook(book)
            }
            val details = mainPhone.bookDetails(book)
            timeline.observe(mainPhone.name, "Book Details: \"${details.mainButton}\", ${details.progressLine}, ${details.timeLeft}")
            mainPhone.screenshot("book details after finished elsewhere")
            findings.expect(
                details.mainButton == "Listen again",
                "Book Details shows a book finished on another device as finished (Listen again)",
            ) { "main button \"${details.mainButton}\", progress line ${details.progressLine}" }

            step("Main phone: Listen again") { mainPhone.tapMainButton(book) }
            val again = mainPhone.waitUntilPlaying(book)
            expectNear("Listen again starts over from the start", again.bookSeconds, 0.0, tolerance = 3.0)
            listen(mainPhone, 20.seconds)
            val paused = pauseInApp(mainPhone, book).bookSeconds
            val server = awaitServer(book) { it != null && !it.isFinished && it.currentTime > 5 }
            findings.expect(
                server != null && !server.isFinished,
                "Listening again un-finishes the book on the server",
            ) { "server: $server" }
            expectNear("The server has the new place after listening again", server?.currentTime, paused, tolerance = 2.0)
        }

    @Test
    fun `progress reset elsewhere isn't brought back by the paused phone`() =
        scenario(
            "Progress reset on another device",
            "The listener had the book paused on the main phone. Wanting to start over, they discard its progress from " +
                "the PC (as the web client's Reset Progress does). Later they open the app on the main phone, see the book " +
                "in the mini player and press Play.",
        ) {
            val book = book("The Return of Sherlock Holmes")
            freshStart(book, listOf(mainPhone))
            step("Main phone: listen, pause, leave the app") { startListening(mainPhone, book) }
            listen(mainPhone, 30.seconds)
            val before = pauseInApp(mainPhone, book).bookSeconds
            val pausedAt = System.currentTimeMillis()
            mainPhone.closeNowPlayingIfOpen()
            mainPhone.background()

            step("PC: discard the book's progress") { server.deleteProgress(book.id) }
            awaitServer(book) { it == null }
            passSince(pausedAt, 65.seconds, "time passes")

            step("Main phone: open the app, look at the book") {
                mainPhone.foreground()
                pass(3.seconds, "the app settles")
            }
            val miniPlayer = observePlayer(mainPhone, book, "mini player's book")
            mainPhone.openBook(book)
            val details = mainPhone.bookDetails(book)
            timeline.observe(mainPhone.name, "Book Details: \"${details.mainButton}\", ${details.progressLine}, ${details.timeLeft}")
            mainPhone.screenshot("book details after reset elsewhere")
            if (details.mainButton != "Play") {
                findings.annoyance(
                    "Book Details still shows progress discarded on another device",
                    "After the reset, Book Details reads \"${details.mainButton}\" (${details.progressLine}).",
                )
            }

            step("Main phone: press Play in the mini player") { mainPhone.tapControl("Play") }
            val resumed = mainPhone.waitUntilPlaying(book)
            timeline.observe(mainPhone.name, "plays from ${Phone.fmt(resumed.bookSeconds)}")
            listen(mainPhone, 20.seconds)
            pauseInApp(mainPhone, book)
            val server = awaitServer(book, 10.seconds) { it != null }
            if (server != null && resumed.bookSeconds > 10) {
                findings.annoyance(
                    "A paused phone brings back progress discarded on another device",
                    "Progress was reset on the PC at ${Phone.fmt(before)}. The main phone's mini player still held the book " +
                        "(${miniPlayer ?: "nothing"}), Book Details read \"${details.mainButton}\", and Play resumed from " +
                        "${Phone.fmt(resumed.bookSeconds)}; the server has ${Phone.fmt(server.currentTime)} again. The player only " +
                        "follows records that exist (followLoadedRecord filters out null), so a record that disappears never moves it.",
                )
            }
        }
}
