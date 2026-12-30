package org.evoionosp.abstrak.e2e.scenarios

import kotlin.math.abs
import kotlin.time.Duration.Companion.seconds
import org.evoionosp.abstrak.e2e.Scenario
import org.evoionosp.abstrak.e2e.app.Phone
import org.evoionosp.abstrak.e2e.scenario
import org.evoionosp.abstrak.e2e.server.Book
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

/** Listening without a network (a downloaded book on the subway or a plane), or with a home network but no internet. */
@Tag("offline")
class OfflineScenarios {
    /** Downloads [book] on [phone], listens online, goes offline and listens on; returns (online place, offline place). */
    private fun Scenario.listenOnThenOffline(
        phone: Phone,
        book: Book,
    ): Pair<Double, Double> {
        step("${phone.name}: download the book, start it online") {
            phone.openBook(book)
            phone.downloadBook(book)
            phone.tapMainButton(book)
            phone.waitUntilPlaying(book)
        }
        listen(phone, 20.seconds)
        val online = awaitServer(book) { it != null }?.currentTime ?: 0.0
        step("${phone.name}: go underground (airplane mode) and keep listening") { phone.airplaneMode(true) }
        listen(phone, 40.seconds)
        val offline = pauseInApp(phone, book).bookSeconds
        val record = phone.record(book)
        timeline.observe(phone.name, "queued on the device: ${record.queuedSeconds?.let(Phone::fmt)}; server still ${Phone.fmt(online)}")
        findings.expect(
            record.queuedSeconds != null && abs(record.queuedSeconds - offline) < 2,
            "An offline pause queues its place on the device",
        ) { "queued ${record.queuedSeconds}, paused at ${Phone.fmt(offline)}" }
        return online to offline
    }

    @Test
    fun `offline listening reaches the server when the network comes back`() =
        scenario(
            "Offline commute, then back online",
            "The listener downloads a book, listens on the subway with no signal, pauses at their stop and gets signal " +
                "back on the street.",
        ) {
            val book = book("Four Noncanonical Sherlock Holmes Short Stories")
            freshStart(book, listOf(mainPhone))
            val (_, offline) = listenOnThenOffline(mainPhone, book)
            step("Main phone: signal is back") { mainPhone.airplaneMode(false) }
            expectServerNear(
                "The offline listening reaches the server once the network is back",
                book,
                offline,
                tolerance = 2.0,
                timeout = 30.seconds,
            )
            val record = mainPhone.record(book)
            findings.expect(record.queuedSeconds == null, "The queue empties once the server has the place") { "still queued: $record" }
        }

    @Test
    fun `offline listening reaches the server after the system killed the app`() =
        scenario(
            "Offline, then the app is killed",
            "The listener listens offline on a flight and pauses. The phone, short of memory, kills the app in the " +
                "background. They land and the phone gets a network; they don't open the app.",
        ) {
            val book = book("As You Like It")
            freshStart(book, listOf(mainPhone))
            val (online, offline) = listenOnThenOffline(mainPhone, book)
            step("Main phone: leave the app; the system kills it") {
                mainPhone.background()
                pass(2.seconds, "the app goes to the background")
                mainPhone.killProcess()
            }
            step("Main phone: land, the network comes back, the app stays closed") { mainPhone.airplaneMode(false) }
            val server = awaitServer(book, 120.seconds) { it != null && abs(it.currentTime - offline) < 2 }
            val delivered = server != null && abs(server.currentTime - offline) < 2
            findings.expect(delivered, "Offline listening reaches the server after the app was killed, without opening it") {
                "after 2 minutes online the server still has ${server?.currentTime?.let(Phone::fmt)} (offline place " +
                    "${Phone.fmt(offline)}, online place ${Phone.fmt(online)}); app running: ${mainPhone.isRunning()}"
            }
        }

    @Test
    fun `a download at home while the internet is down`() =
        scenario(
            "Downloading at home with the internet down",
            "The listener's internet connection is down, but the server on their home network still answers. Before a " +
                "trip they download a book on the main phone, listen to its start from the server and bookmark a moment.",
        ) {
            val book = book("Short Poetry Collection 244")
            freshStart(book, listOf(mainPhone))
            mainPhone.device.withoutInternet {
                timeline.step("The home internet goes down; the server on the home network still answers")
                val downloadAt = System.currentTimeMillis()
                step("Main phone: download the book, then play it") {
                    mainPhone.openBook(book)
                    mainPhone.startDownload(book)
                    mainPhone.tapMainButton(book)
                }
                val streamed = mainPhone.waitUntilPlaying(book)
                timeline.observe(mainPhone.name, "plays from the server at ${Phone.fmt(streamed.bookSeconds)}")
                listen(mainPhone, 20.seconds)
                val bookmarkAt = addBookmarkInNowPlaying(mainPhone, book)
                passSince(downloadAt, 60.seconds, "the download has had a minute")
                val paused = pauseInApp(mainPhone, book).bookSeconds
                val progress = expectServerNear("Progress saves still reach the server on the home network", book, paused, 2.0)
                // the fresh start deleted the book's bookmarks: any the server has now came from the phone
                val bookmarkSent = eventually(10.seconds) { server.bookmarks(book.id).isNotEmpty() }
                val downloaded = mainPhone.downloadedTracks(book)
                val states =
                    mainPhone
                        .query("select status, count(*) from track_downloads where audiobookId='${book.id}' group by status")
                        .joinToString { "${it.getOrNull(1)} ${it.getOrNull(0)}" }
                mainPhone.closeNowPlayingIfOpen()
                val button =
                    mainPhone.device
                        .ui()
                        .findAll { "ownload" in it.desc }
                        .map { it.desc }
                mainPhone.screenshot("download waiting without internet")
                timeline.observe(
                    mainPhone.name,
                    "a minute after Download: $downloaded of ${book.tracks.size} tracks downloaded ($states); download " +
                        "button $button; bookmark on the server: $bookmarkSent",
                )
                if (progress != null && downloaded == 0) {
                    findings.annoyance(
                        "Downloads wait without a word while the home internet is down",
                        "The main phone played the book from the server on the home network and its saves reached the server, " +
                            "yet a minute after Download none of its ${book.tracks.size} tracks had started ($states), and Book " +
                            "Details shows only a spinning button $button, with no word of what it waits for. Downloads are " +
                            "WorkManager work with NetworkType.CONNECTED, which JobScheduler holds until Android validates the " +
                            "network (reaches Google's connectivity check), while AndroidConnectivityObserver counts any network " +
                            "with NET_CAPABILITY_INTERNET as online. A server reached over a home network without internet access " +
                            "(an outage, a network kept off the internet, a firewall that blocks the check) never downloads.",
                    )
                }
                if (progress != null && !bookmarkSent) {
                    findings.annoyance(
                        "Bookmarks stay on the phone while the home internet is down",
                        "A bookmark added near ${Phone.fmt(bookmarkAt)} hadn't reached the server half a minute later, though " +
                            "the progress saves made meanwhile had: bookmarks are sent only from a WorkManager job " +
                            "(BookmarkSync, NetworkType.CONNECTED), which waits for a validated network, so the listener's other " +
                            "devices on the same home network don't see them.",
                    )
                }
            }
            timeline.step("The home internet is back")
            val downloaded = eventually(120.seconds) { mainPhone.downloadedTracks(book) >= book.tracks.size }
            findings.expect(downloaded, "The download runs once the internet is back") {
                "after 2 minutes ${mainPhone.downloadedTracks(book)} of ${book.tracks.size} tracks are downloaded"
            }
            val bookmarked = eventually(30.seconds) { server.bookmarks(book.id).isNotEmpty() }
            findings.expect(bookmarked, "The bookmark reaches the server once the internet is back") {
                "the server has ${server.bookmarks(book.id)}"
            }
        }

    @Test
    fun `offline listening meets newer listening on another device`() =
        scenario(
            "Offline listening meets the work phone",
            "In the morning the listener listens offline on the main phone (subway). At the office the work phone " +
                "doesn't know about it yet and starts from the last place the server had; they listen a little and pause. " +
                "In the evening the main phone gets signal again.",
        ) {
            val book = book("The Adventure of the Red Circle")
            freshStart(book, listOf(mainPhone, workPhone))
            val (online, offline) = listenOnThenOffline(mainPhone, book)
            mainPhone.background()

            step("Work phone: open the book and continue") { startListening(workPhone, book) }
            val workStart = workPhone.playback(book)!!.bookSeconds
            expectNear("The work phone starts from the last place the server had", workStart, online, tolerance = 3.0)
            listen(workPhone, 20.seconds)
            val work = pauseInApp(workPhone, book).bookSeconds

            step("Main phone: signal is back") { mainPhone.airplaneMode(false) }
            pass(10.seconds, "the queued place is sent or dropped")
            val server = serverProgress(book)!!.currentTime
            val record = mainPhone.record(book)
            mainPhone.foreground()
            pass(3.seconds, "the app settles")
            val shown = observePlayer(mainPhone, book, "main phone's paused player")
            timeline.observe("Server", "has ${Phone.fmt(server)}; main phone's queue: ${record.queuedSeconds?.let(Phone::fmt)}")
            when {
                abs(server - work) < 2 -> {
                    findings.annoyance(
                        "Offline listening is dropped when another device listened later, even to an earlier part",
                        "The main phone listened offline up to ${Phone.fmt(offline)}; the work phone, not knowing, listened " +
                            "from ${Phone.fmt(online)} to ${Phone.fmt(work)}. Back online, the main phone's queued place lost " +
                            "to the work phone's newer record (ProgressMerge: most recent wins), so " +
                            "${"%.0f".format(offline - work)} s of offline listening vanish from every device without a prompt; " +
                            "the main phone now shows ${shown ?: "nothing"}.",
                    )
                    expectNear("The main phone's paused player follows the record that won", shown?.bookSeconds, work, tolerance = 2.0)
                }

                abs(server - offline) < 2 -> {
                    findings.bug(
                        "An older offline place overwrote newer listening from another device",
                        "The server took the main phone's offline ${Phone.fmt(offline)} over the work phone's later ${Phone.fmt(work)}.",
                    )
                }

                else -> {
                    findings.bug(
                        "The phones and the server disagree after the offline phone comes back",
                        "server ${Phone.fmt(server)}, main phone ${shown ?: "nothing"}, work phone ${Phone.fmt(work)}, offline " +
                            "place ${Phone.fmt(offline)}",
                    )
                }
            }
        }
}
