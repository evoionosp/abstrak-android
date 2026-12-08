package org.evoionosp.abstrak.e2e.scenarios

import kotlin.math.abs
import kotlin.time.Duration.Companion.seconds
import org.evoionosp.abstrak.e2e.app.Phone
import org.evoionosp.abstrak.e2e.scenario
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

/** Bookmarks the listener makes on one device and expects on the others. */
@Tag("bookmarks")
class BookmarkScenarios {
    @Test
    fun `bookmarks follow the listener across devices`() =
        scenario(
            "Bookmarks across devices",
            "The listener bookmarks a moment on the main phone during the commute and another one from the PC. On the " +
                "work phone they expect both, delete the PC's, and expect it gone on the main phone too.",
        ) {
            val book = book("The Adventures of a Man of Science")
            freshStart(book, listOf(mainPhone, workPhone))

            step("Main phone: listen, then add a bookmark in Now Playing") { startListening(mainPhone, book) }
            listen(mainPhone, 20.seconds)
            val at = addBookmarkInNowPlaying(mainPhone, book)
            eventually(30.seconds) { server.bookmarks(book.id).any { abs(it.time - at) < 3 } }
            val fromPhone = server.bookmarks(book.id)
            val phoneMark = fromPhone.firstOrNull { abs(it.time - at) < 3 }
            findings.expect(phoneMark != null, "A bookmark added on the phone reaches the server") {
                "the server's bookmarks: $fromPhone (added near ${Phone.fmt(at)})"
            }

            step("PC: add a bookmark from the web client") { server.addBookmark(book.id, 300.0, "Idea from the PC") }

            step("Work phone: open the book's bookmarks") { startListening(workPhone, book) }
            val onWork = bookmarksInNowPlaying(workPhone, book)
            findings.expect("Idea from the PC" in onWork, "The work phone lists the PC's bookmark") { "it lists $onWork" }
            findings.expect(phoneMark == null || phoneMark.title in onWork, "The work phone lists the main phone's bookmark") {
                "it lists $onWork, the main phone's is \"${phoneMark?.title}\""
            }

            step("Work phone: delete the PC's bookmark") {
                val tree = workPhone.device.ui()
                workPhone.device.tap(tree.desc("More options for Idea from the PC") ?: error("no options for the PC's bookmark"))
                workPhone.device.tap(
                    workPhone.device.waitForUi("the Delete option", 10.seconds) { it.text("Delete") != null }.text("Delete")!!,
                )
                pass(3.seconds, "the deletion is sent")
                workPhone.closeSheet()
            }
            eventually(30.seconds) { server.bookmarks(book.id).none { it.title == "Idea from the PC" } }
            val afterDelete = server.bookmarks(book.id)
            findings.expect(
                afterDelete.none { it.title == "Idea from the PC" },
                "A bookmark deleted on the work phone is deleted on the server",
            ) {
                "the server still has $afterDelete"
            }

            step("Main phone: look at the bookmarks again") { mainPhone.closeNowPlayingIfOpen() }
            val onMain = bookmarksInNowPlaying(mainPhone, book)
            findings.expect("Idea from the PC" !in onMain, "The main phone drops the bookmark deleted on the work phone") {
                "it still lists $onMain"
            }
            mainPhone.closeSheet()
        }
}
