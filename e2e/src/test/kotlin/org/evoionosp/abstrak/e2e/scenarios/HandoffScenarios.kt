package org.evoionosp.abstrak.e2e.scenarios

import kotlin.math.abs
import kotlin.time.Duration.Companion.seconds
import org.evoionosp.abstrak.e2e.app.Phone
import org.evoionosp.abstrak.e2e.scenario
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

/** A day of moving one book between devices that are all online. */
@Tag("handoff")
class HandoffScenarios {
    @Test
    fun `work phone picks up where the main phone paused`() =
        scenario(
            "Morning handoff to the work phone",
            "On the commute the listener plays a book on the main phone and pauses it on arrival. At the desk they " +
                "open the same book on the work phone and expect it to continue where they stopped.",
        ) {
            val book = book("The Impossibles")
            freshStart(book, listOf(mainPhone, workPhone))

            step("Main phone: listen on the commute, then pause in the app") {
                startListening(mainPhone, book)
                listen(mainPhone, 35.seconds)
            }
            val paused = pauseInApp(mainPhone, book).bookSeconds
            expectServerNear("The server has the main phone's place after the pause", book, paused, tolerance = 2.0)

            step("Work phone: open the book and continue") {
                val details = workPhone.also { it.openBook(book) }.bookDetails(book)
                timeline.observe(
                    workPhone.name,
                    "Book Details shows \"${details.mainButton}\", ${details.progressLine}, ${details.timeLeft}",
                )
                findings.expect(details.mainButton.startsWith("Continue"), "Book Details offers to continue a book started elsewhere") {
                    "the main button reads \"${details.mainButton}\""
                }
                workPhone.tapMainButton(book)
            }
            val started = workPhone.waitUntilPlaying(book)
            expectNear("The work phone starts where the main phone paused", started.bookSeconds, paused, tolerance = 3.0)

            step("Work phone: listen a little, then pause") { listen(workPhone, 20.seconds) }
            val workPaused = pauseInApp(workPhone, book).bookSeconds
            expectServerNear("The server has the work phone's place after the pause", book, workPaused, tolerance = 2.0)
        }

    @Test
    fun `main phone left paused all day follows the work phone when opened`() =
        scenario(
            "Evening: the paused main phone catches up",
            "The listener started the book from its page on the main phone in the morning, paused, and put the phone " +
                "away with the app on that page. At lunch they listened further on the work phone. In the evening they " +
                "open the app on the main phone, check where they are, and press Play in the mini player.",
        ) {
            val book = book("Bhagavad Gita")
            freshStart(book, listOf(mainPhone, workPhone))

            step("Main phone: listen, pause in the app, leave the app on the book's page") { startListening(mainPhone, book) }
            listen(mainPhone, 25.seconds)
            val morning = pauseInApp(mainPhone, book).bookSeconds
            val mainPausedAt = System.currentTimeMillis()
            mainPhone.closeNowPlayingIfOpen()
            mainPhone.background()

            step("Work phone: continue from the main phone's place, listen further, pause") { startListening(workPhone, book) }
            listen(workPhone, 30.seconds)
            val lunch = pauseInApp(workPhone, book).bookSeconds
            expectServerNear("The server has the work phone's place", book, lunch, tolerance = 2.0)
            passSince(mainPausedAt, 65.seconds, "time passes: the main phone's pause becomes a long one")

            val openedAt = System.currentTimeMillis()
            step("Main phone: open the app again (it comes back on the book's page)") { mainPhone.foreground() }
            pass(4.seconds, "the app settles")
            mainPhone.screenshot("main phone back on the book page")
            val refreshes = mainPhone.progressRefreshesSince(openedAt)
            val details = mainPhone.bookDetails(book)
            val shown = observePlayer(mainPhone, book, "paused player after coming back")
            timeline.observe(mainPhone.name, "Book Details shows \"${details.mainButton}\"; read every book's progress $refreshes time(s)")
            if (shown == null || abs(shown.bookSeconds - lunch) > 2.0) {
                findings.bug(
                    "Coming back to the app on a book's page doesn't catch up with other devices",
                    "After the work phone listened up to ${Phone.fmt(lunch)}, the main phone came back on Book Details and read " +
                        "the server's progress $refreshes time(s): its mini player still holds ${shown ?: "nothing"} and Book " +
                        "Details reads \"${details.mainButton}\" (the morning's ${Phone.fmt(morning)}). The refresh on coming " +
                        "back lives only in Home's ForegroundRefreshEffect (CatalogEffects), so no other screen triggers it; any " +
                        "seek, chapter or bookmark tap from here saves the stale place (see the lock-screen rewind scenario).",
                )
            }

            step("Main phone: press Play in the mini player") { mainPhone.tapControl("Play") }
            val resumed = mainPhone.waitUntilPlaying(book)
            expectNear("Play after a long pause continues from the work phone's place", resumed.bookSeconds, lunch, tolerance = 3.0)
            listen(mainPhone, 20.seconds)
            val evening = pauseInApp(mainPhone, book).bookSeconds
            expectServerNear("The server ends at the main phone's evening place", book, evening, tolerance = 2.0)
        }

    @ParameterizedTest(name = "left on {0}")
    @ValueSource(strings = ["Home", "Library"])
    fun `coming back to the app catches up with the other devices`(screen: String) =
        scenario(
            "Back to the app from the $screen tab",
            "The listener paused on the main phone and left the app on the $screen tab. After listening on the work " +
                "phone they come back to the main phone's app and expect the mini player to show the work phone's place " +
                "before they press Play.",
        ) {
            val book = book(if (screen == "Home") "Dramatic Scene and Story Collection Vol. 001" else "Pep: Poise, Efficiency, Peace")
            freshStart(book, listOf(mainPhone, workPhone))

            step("Main phone: listen, pause, go to the $screen tab, leave the app") { startListening(mainPhone, book) }
            listen(mainPhone, 25.seconds)
            val morning = pauseInApp(mainPhone, book).bookSeconds
            val mainPausedAt = System.currentTimeMillis()
            mainPhone.openTab(screen)
            mainPhone.background()

            step("Work phone: continue and listen further") { startListening(workPhone, book) }
            listen(workPhone, 30.seconds)
            val lunch = pauseInApp(workPhone, book).bookSeconds
            expectServerNear("The server has the work phone's place", book, lunch, tolerance = 2.0)
            passSince(mainPausedAt, 65.seconds, "time passes")

            val openedAt = System.currentTimeMillis()
            step("Main phone: open the app again (it comes back on the $screen tab)") { mainPhone.foreground() }
            pass(4.seconds, "the app settles")
            mainPhone.screenshot("main phone back on $screen")
            val refreshes = mainPhone.progressRefreshesSince(openedAt)
            timeline.observe(mainPhone.name, "read every book's progress $refreshes time(s) since it came back")
            val shown = observePlayer(mainPhone, book, "paused player after coming back")
            if (shown == null || abs(shown.bookSeconds - lunch) > 2.0) {
                findings.bug(
                    "Coming back to the app on the $screen tab doesn't catch up with other devices",
                    "After listening elsewhere up to ${Phone.fmt(lunch)}, the main phone came back on $screen and read the " +
                        "server's progress $refreshes time(s); its paused player still shows ${shown ?: "nothing"} (morning " +
                        "place ${Phone.fmt(morning)}).",
                )
            } else {
                timeline.observe("check", "OK: the paused player caught up on $screen")
            }

            step("Main phone: press Play in the mini player") { mainPhone.tapControl("Play") }
            val resumed = mainPhone.waitUntilPlaying(book)
            expectNear("Play after a long pause continues from the work phone's place", resumed.bookSeconds, lunch, tolerance = 3.0)
            listen(mainPhone, 3.seconds)
            pauseInApp(mainPhone, book)
        }
}
