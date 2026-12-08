package org.evoionosp.abstrak.e2e.scenarios

import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import org.evoionosp.abstrak.e2e.Scenario
import org.evoionosp.abstrak.e2e.app.Phone
import org.evoionosp.abstrak.e2e.app.PhonePlayback
import org.evoionosp.abstrak.e2e.server.Book

// What a listener does on a phone, in the words of the scenarios.

/** Opens the book from Search and taps its main button (Play or Continue); returns where it started playing. */
fun Scenario.startListening(
    phone: Phone,
    book: Book,
): PhonePlayback {
    phone.openBook(book)
    phone.tapMainButton(book)
    val playing = phone.waitUntilPlaying(book)
    timeline.observe(phone.name, "plays from ${Phone.fmt(playing.bookSeconds)}")
    return playing
}

/** Keeps listening for [duration]: long enough for the app's 15-second saves when it's 20 s or more. */
fun Scenario.listen(
    phone: Phone,
    duration: Duration,
) = pass(duration, "${phone.name} keeps playing")

/** Pauses with the player's own button, in Now Playing or the mini player; returns where it paused. */
fun Scenario.pauseInApp(
    phone: Phone,
    book: Book,
): PhonePlayback {
    phone.tapControl("Pause")
    val paused = phone.waitUntilPaused(book)
    timeline.observe(phone.name, "paused at ${Phone.fmt(paused.bookSeconds)}")
    return paused
}

/** Pauses from the lock screen or a headset; returns where it paused. */
fun Scenario.pauseFromLockScreen(
    phone: Phone,
    book: Book,
): PhonePlayback {
    phone.mediaButton("pause")
    val paused = phone.waitUntilPaused(book)
    timeline.observe(phone.name, "paused at ${Phone.fmt(paused.bookSeconds)}")
    return paused
}

/** Opens the Bookmarks sheet in Now Playing and returns the titles it lists. */
fun Scenario.bookmarksInNowPlaying(
    phone: Phone,
    book: Book,
): List<String> {
    phone.openNowPlaying(book)
    phone.device.tap(phone.device.waitForUi("the Bookmarks button", 10.seconds) { it.text("Bookmarks") != null }.text("Bookmarks")!!)
    phone.device.waitForUi("the bookmarks sheet", 15.seconds) { tree -> tree.nodes.any { it.text.startsWith("Add bookmark") } }
    pass(2.seconds, "the sheet refreshes from the server")
    val titles =
        phone.device
            .ui()
            .findAll { it.desc.startsWith("More options for ") }
            .map { it.desc.removePrefix("More options for ") }
    timeline.observe(phone.name, "bookmarks sheet lists: $titles")
    return titles
}

/** Adds a bookmark from the Bookmarks sheet in Now Playing, closes the sheet; returns where, as the Add button read. */
fun Scenario.addBookmarkInNowPlaying(
    phone: Phone,
    book: Book,
): Double {
    bookmarksInNowPlaying(phone, book)
    val add = phone.device.ui().find { it.text.startsWith("Add bookmark") } ?: error("${phone.name}: no Add bookmark")
    val at = clockSeconds(add.text) ?: error("${phone.name}: no place in \"${add.text}\"")
    phone.device.tap(add)
    pass(2.seconds, "the bookmark is added")
    phone.screenshot("bookmark added")
    phone.closeSheet()
    timeline.observe(phone.name, "bookmarked ${Phone.fmt(at)}")
    return at
}

private val CLOCK_TIME = Regex("""(\d+):(\d{2})(?::(\d{2}))?$""")

/** The seconds in a place the app shows as a clock time at the end of a label ("0:32", "1:02:03"). */
private fun clockSeconds(label: String): Double? {
    val (first, second, third) = CLOCK_TIME.find(label.trim())?.destructured ?: return null
    return if (third.isEmpty()) {
        first.toDouble() * 60 + second.toDouble()
    } else {
        first.toDouble() * 3600 + second.toDouble() * 60 + third.toDouble()
    }
}

fun Phone.closeSheet() {
    device.key("KEYCODE_BACK")
    Thread.sleep(800)
}

/** Where the phone's player is now, recorded in the timeline. */
fun Scenario.observePlayer(
    phone: Phone,
    book: Book,
    label: String = "player",
): PhonePlayback? {
    val now = phone.playback(book)
    timeline.observe(phone.name, "$label: ${now ?: "nothing loaded"}")
    return now
}

/** Waits for the server to hold [seconds] (± [tolerance]) for [book], returning what it holds. */
fun Scenario.expectServerNear(
    what: String,
    book: Book,
    seconds: Double,
    tolerance: Double = 3.0,
    timeout: Duration = 20.seconds,
): Double? {
    val record = awaitServer(book, timeout) { it != null && kotlin.math.abs(it.currentTime - seconds) <= tolerance }
    expectNear(what, record?.currentTime, seconds, tolerance)
    return record?.currentTime
}

/** Waits until [duration] has passed since [sinceMillis]: the app treats a pause of more than a minute as long. */
fun Scenario.passSince(
    sinceMillis: Long,
    duration: Duration,
    why: String,
) {
    val left = sinceMillis + duration.inWholeMilliseconds - System.currentTimeMillis()
    if (left > 0) pass(kotlin.time.Duration.parse("${left}ms"), why)
}

/** The app's calls to read every book's progress (GET /api/me) since [sinceMillis]. */
fun Phone.progressRefreshesSince(sinceMillis: Long): Int =
    org.evoionosp.abstrak.e2e.app.AppLog
        .progressRefreshes(appLog())
        .count { it.atMillis >= sinceMillis }

/** The app's progress saves (PATCH) of [book] since [sinceMillis]. */
fun Phone.progressSavesSince(
    book: Book,
    sinceMillis: Long,
): Int =
    org.evoionosp.abstrak.e2e.app.AppLog
        .progressSaves(appLog(), book.id)
        .count { it.atMillis >= sinceMillis }

/** The lowest the server's place fell between two of its records during the scenario, in seconds (0 when never). */
fun Scenario.biggestServerRegression(book: Book): Double {
    val places = watcher.history(book).mapNotNull { it.progress?.currentTime }
    return places.zipWithNext { a, b -> a - b }.maxOrNull()?.coerceAtLeast(0.0) ?: 0.0
}

/** Polls [check] until it holds or [timeout] passes; returns whether it held. */
fun eventually(
    timeout: Duration,
    check: () -> Boolean,
): Boolean {
    val deadline = System.currentTimeMillis() + timeout.inWholeMilliseconds
    while (System.currentTimeMillis() < deadline) {
        if (check()) return true
        Thread.sleep(700)
    }
    return check()
}
