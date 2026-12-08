package org.evoionosp.abstrak.e2e.scenarios

import kotlin.math.abs
import kotlin.time.Duration.Companion.seconds
import org.evoionosp.abstrak.e2e.app.Phone
import org.evoionosp.abstrak.e2e.scenario
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

/** A phone whose player still holds a book that another device has since moved on. */
@Tag("stale")
class StalePlayerScenarios {
    @Test
    fun `lock screen rewind on a phone left paused keeps the newer listening`() =
        scenario(
            "Lock-screen rewind on a phone left paused",
            "The listener paused on the main phone and later listened further on the work phone. Picking up the main " +
                "phone, they tap \"rewind 15 s\" on the lock screen to catch the thread, then Play, without opening the " +
                "app. They expect to hear the last bit of what they heard on the work phone, not the morning's.",
        ) {
            val book = book("Amphitryon")
            freshStart(book, listOf(mainPhone, workPhone))

            step("Main phone: listen, pause from the lock screen, leave the app") { startListening(mainPhone, book) }
            listen(mainPhone, 25.seconds)
            val morning = pauseFromLockScreen(mainPhone, book).bookSeconds
            mainPhone.background()

            step("Work phone: continue and listen further, pause") { startListening(workPhone, book) }
            listen(workPhone, 40.seconds)
            val work = pauseInApp(workPhone, book).bookSeconds
            expectServerNear("The server has the work phone's place", book, work, tolerance = 2.0)

            val rewoundAt = System.currentTimeMillis()
            step("Main phone: rewind 15 s from the lock screen") { mainPhone.mediaButton("rewind") }
            pass(3.seconds, "the rewind lands")
            val afterRewind = observePlayer(mainPhone, book, "after the rewind")
            val serverAfterRewind = serverProgress(book)?.currentTime
            timeline.observe("Server", "after the rewind: ${serverAfterRewind?.let(Phone::fmt)}")
            val saves = mainPhone.progressSavesSince(book, rewoundAt)
            if (serverAfterRewind != null && serverAfterRewind < work - 20) {
                findings.bug(
                    "A seek on a phone left paused overwrites newer listening from another device",
                    "The work phone had saved ${Phone.fmt(work)}. One lock-screen rewind on the main phone, paused at the " +
                        "morning's ${Phone.fmt(morning)}, sent $saves progress save(s) at once and the server now has " +
                        "${Phone.fmt(serverAfterRewind)}: ${"%.0f".format(work - serverAfterRewind)} s of the work phone's " +
                        "listening are gone, and every device will now follow the main phone back. A seek saves straight away " +
                        "(seekAndSave / onPositionDiscontinuity → saveCurrentProgressAsync) without asking the server first, " +
                        "and resets the long-pause clock (restartPause), so the next Play doesn't ask either.",
                )
            }

            step("Main phone: press Play on the lock screen") { mainPhone.mediaButton("play") }
            val playing = mainPhone.waitUntilPlaying(book)
            timeline.observe(mainPhone.name, "plays from ${Phone.fmt(playing.bookSeconds)}")
            pass(3.seconds, "the server's answer, if any, lands")
            val heard = observePlayer(mainPhone, book, "3 s into playing")
            expectNear(
                "After rewinding, the main phone plays the end of what the work phone heard",
                heard?.bookSeconds,
                work - 15 + 3,
                tolerance = 6.0,
                "Rewound to ${afterRewind?.bookSeconds?.let(Phone::fmt)}: the morning's place minus 15 s, not the work phone's.",
            )
            listen(mainPhone, 17.seconds)
            val end = pauseFromLockScreen(mainPhone, book).bookSeconds
            val server = awaitServer(book) { it != null && abs(it.currentTime - end) < 2 }
            timeline.observe("Server", "ends at ${server?.currentTime?.let(Phone::fmt)}; the work phone had reached ${Phone.fmt(work)}")
        }

    @Test
    fun `headset play after a long pause jumps to the newer place`() =
        scenario(
            "Headset Play on a phone left paused",
            "The listener paused on the main phone in the morning, listened further on the work phone at lunch, and in " +
                "the evening presses Play on their headphones connected to the main phone.",
        ) {
            val book = book("The Camera Fiend")
            freshStart(book, listOf(mainPhone, workPhone))

            step("Main phone: listen, pause from the headset, leave the app") { startListening(mainPhone, book) }
            listen(mainPhone, 25.seconds)
            val morning = pauseFromLockScreen(mainPhone, book).bookSeconds
            val mainPausedAt = System.currentTimeMillis()
            mainPhone.background()

            step("Work phone: continue and listen further, pause") { startListening(workPhone, book) }
            listen(workPhone, 35.seconds)
            val work = pauseInApp(workPhone, book).bookSeconds
            expectServerNear("The server has the work phone's place", book, work, tolerance = 2.0)
            passSince(mainPausedAt, 65.seconds, "the main phone's pause becomes a long one")

            step("Main phone: press Play on the headset") { mainPhone.mediaButton("play") }
            val started = mainPhone.waitUntilPlaying(book)
            timeline.observe(mainPhone.name, "starts at ${Phone.fmt(started.bookSeconds)}")
            pass(4.seconds, "the server's answer lands")
            val now = observePlayer(mainPhone, book, "4 s into playing")
            expectNear(
                "Headset Play after a long pause jumps to the work phone's newer place",
                now?.bookSeconds,
                work + 4,
                tolerance = 4.0,
                "The morning's place was ${Phone.fmt(morning)}.",
            )
            listen(mainPhone, 16.seconds)
            val end = pauseFromLockScreen(mainPhone, book).bookSeconds
            val server = expectServerNear("The server ends at the main phone's place", book, end, tolerance = 2.0)
            findings.expect(server == null || server >= work - 1, "The evening's listening doesn't fall behind the lunch's") {
                "the server ends at ${server?.let(Phone::fmt)}, behind the work phone's ${Phone.fmt(work)}"
            }
        }

    @Test
    fun `two phones playing at once settle on the last one paused`() =
        scenario(
            "Two phones playing at once",
            "The listener forgets the work phone playing in a drawer and starts the same book on the main phone. Both " +
                "play for a while; then they notice and stop the work phone, keep listening on the main phone and pause.",
        ) {
            val book = book("The Antifederalist Papers")
            freshStart(book, listOf(mainPhone, workPhone))

            step("Work phone: start the book and leave it playing") { startListening(workPhone, book) }
            listen(workPhone, 20.seconds)
            step("Main phone: start the same book") { startListening(mainPhone, book) }
            pass(45.seconds, "both phones play")
            val workStopped = pauseFromLockScreen(workPhone, book).bookSeconds
            workPhone.openTab("Home")
            workPhone.background()
            listen(mainPhone, 20.seconds)
            val mainStopped = pauseInApp(mainPhone, book).bookSeconds
            expectServerNear("The server ends at the main phone's place, the last paused", book, mainStopped, tolerance = 2.0)
            val regression = biggestServerRegression(book)
            if (regression >= 2) {
                findings.info(
                    "Two phones playing at once overwrite each other on the server",
                    "While both played, the server's place jumped back by up to ${"%.0f".format(regression)} s between " +
                        "saves (work phone stopped at ${Phone.fmt(workStopped)}, main phone at ${Phone.fmt(mainStopped)}). " +
                        "Each phone saves every 15 s and neither hears of the other while it plays.",
                )
            } else {
                timeline.observe("Server", "never went back more than ${"%.1f".format(regression)} s while both phones played")
            }

            step("Work phone: open the app again") { workPhone.foreground() }
            pass(4.seconds, "the app settles")
            val shown = observePlayer(workPhone, book, "work phone's paused player")
            expectNear(
                "The work phone's paused player follows the main phone's newer place",
                shown?.bookSeconds,
                mainStopped,
                tolerance = 2.0,
            )
        }

    @Test
    fun `rewinding in the app after coming back keeps the newer listening`() =
        scenario(
            "In-app rewind after coming back",
            "The listener paused on the main phone and put it away with the app on the book's page. After listening " +
                "further on the work phone, they open the app on the main phone and tap \"rewind 15 s\" in the mini player " +
                "to recap before pressing Play.",
        ) {
            val book = book("Aventuras de Sherlock Holmes")
            freshStart(book, listOf(mainPhone, workPhone))

            step("Main phone: listen, pause, leave the app on the book's page") { startListening(mainPhone, book) }
            listen(mainPhone, 25.seconds)
            val morning = pauseInApp(mainPhone, book).bookSeconds
            mainPhone.closeNowPlayingIfOpen()
            mainPhone.background()

            step("Work phone: continue and listen further, pause") { startListening(workPhone, book) }
            listen(workPhone, 40.seconds)
            val work = pauseInApp(workPhone, book).bookSeconds
            expectServerNear("The server has the work phone's place", book, work, tolerance = 2.0)

            step("Main phone: open the app, rewind 15 s in the mini player") {
                mainPhone.foreground()
                pass(3.seconds, "the app settles")
                mainPhone.tapControl("Rewind 15 seconds")
            }
            pass(3.seconds, "the rewind lands")
            val afterRewind = observePlayer(mainPhone, book, "after the rewind")
            val server = serverProgress(book)?.currentTime
            timeline.observe("Server", "after the rewind: ${server?.let(Phone::fmt)}")
            if (server != null && server < work - 20) {
                findings.bug(
                    "Rewinding in the app after coming back overwrites newer listening from another device",
                    "The work phone had saved ${Phone.fmt(work)}. Back in the app on the book's page (no refresh there), one " +
                        "tap on \"rewind 15 s\" in the mini player moved the main phone from the morning's ${Phone.fmt(morning)} " +
                        "to ${afterRewind ?: "nothing"} and saved it: the server now has ${Phone.fmt(server)}.",
                )
            }
            step("Main phone: press Play") { mainPhone.tapControl("Play") }
            val playing = mainPhone.waitUntilPlaying(book)
            expectNear(
                "After the rewind the main phone plays the end of what the work phone heard",
                playing.bookSeconds,
                work - 15,
                tolerance = 6.0,
            )
            listen(mainPhone, 3.seconds)
            pauseInApp(mainPhone, book)
        }

    @Test
    fun `a slow server's newer place still wins when it arrives late`() =
        scenario(
            "Slow home server",
            "The listener's server is at home behind a slow connection. They paused the book on the main phone, " +
                "listened further on the work phone, and later press Play in the main phone's mini player while its " +
                "connection to the server is slow.",
        ) {
            val book = book("The Confessions of Arsène Lupin")
            freshStart(book, listOf(mainPhone, workPhone))

            step("Main phone: listen, pause, leave the app") { startListening(mainPhone, book) }
            listen(mainPhone, 25.seconds)
            val morning = pauseInApp(mainPhone, book).bookSeconds
            val mainPausedAt = System.currentTimeMillis()
            mainPhone.closeNowPlayingIfOpen()
            mainPhone.background()

            step("Work phone: continue and listen further, pause") { startListening(workPhone, book) }
            listen(workPhone, 30.seconds)
            val work = pauseInApp(workPhone, book).bookSeconds
            expectServerNear("The server has the work phone's place", book, work, tolerance = 2.0)
            passSince(mainPausedAt, 65.seconds, "the main phone's pause becomes a long one")

            try {
                mainPhone.slowNetwork(3000)
                val pressedAt = System.currentTimeMillis()
                step("Main phone: open the app and press Play in the mini player") {
                    mainPhone.foreground()
                    mainPhone.tapControl("Play")
                }
                val started = mainPhone.waitUntilPlaying(book, 20.seconds)
                timeline.observe(mainPhone.name, "starts at ${Phone.fmt(started.bookSeconds)} (morning place ${Phone.fmt(morning)})")
                pass(15.seconds, "the slow server's answer arrives")
                val now = observePlayer(mainPhone, book, "15 s later")
                findings.expect(
                    now != null && now.bookSeconds >= work,
                    "Once the slow server answers, the main phone jumps to the work phone's newer place",
                ) { "it plays at ${now ?: "nothing"}; the work phone had reached ${Phone.fmt(work)}" }
                val lowest =
                    watcher
                        .history(book)
                        .filter { it.atMillis >= pressedAt }
                        .mapNotNull { it.progress?.currentTime }
                        .minOrNull()
                if (lowest != null && lowest < work - 2) {
                    findings.annoyance(
                        "A slow server's late answer leaves the server behind for a while",
                        "Before the slow answer arrived the main phone saved its older place: the server went back to " +
                            "${Phone.fmt(lowest)} (the work phone had ${Phone.fmt(work)}). Any device refreshing in that " +
                            "window follows it back.",
                    )
                }
            } finally {
                mainPhone.slowNetwork(0)
            }
            pauseInApp(mainPhone, book)
        }
}
