package org.evoionosp.abstrak.presentation.bookdetails
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookDetail
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.evoionosp.abstrak.domain.audiobook.usecase.ObserveAudiobookDetailUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.ObserveAudiobookUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.ObserveBookProgressUseCase
import org.evoionosp.abstrak.domain.bookmark.model.Bookmark
import org.evoionosp.abstrak.domain.bookmark.usecase.ObserveBookmarksUseCase
import org.evoionosp.abstrak.domain.download.model.TrackDownload
import org.evoionosp.abstrak.domain.download.usecase.ObserveBookDownloadsUseCase

/** A book as the device has it, as Book Details reads it. */
internal data class BookOnDevice(
    /** The catalog's copy; the copy the page was opened from until the device answers, or if the catalog has none. */
    val audiobook: Audiobook,
    /** Whether the device answered for the book; until then [audiobook] is all there is. */
    val isRead: Boolean = false,
    /** The details from an earlier open; null for a book never opened. */
    val detail: AudiobookDetail? = null,
    val progress: PlaybackProgress? = null,
    val bookmarks: List<Bookmark> = emptyList(),
    val downloads: List<TrackDownload> = emptyList(),
)

/**
 * The book Book Details opens on, read from the device just before the page opens, so its first frame draws the book
 * itself, as Home's draws [org.evoionosp.abstrak.presentation.ui.catalog.HomeShelvesSnapshot]'s shelves. Each part
 * is read as the page reads it, so the page's own reads that follow change nothing on screen. Kept for the page
 * opening on the book, which takes it.
 */
@Singleton
class BookDetailsSnapshot
    @Inject
    constructor(
        private val observeAudiobook: ObserveAudiobookUseCase,
        private val observeAudiobookDetail: ObserveAudiobookDetailUseCase,
        private val observeBookProgress: ObserveBookProgressUseCase,
        private val observeBookmarks: ObserveBookmarksUseCase,
        private val observeBookDownloads: ObserveBookDownloadsUseCase,
    ) {
        private class Opening(
            val libraryId: String,
            val audiobookId: String,
            val book: BookOnDevice,
        )

        @Volatile private var opening: Opening? = null

        /** Reads [book] from the device, starting from the copy the page is opened from. */
        suspend fun read(book: Audiobook) {
            val started = Opening(book.libraryId, book.id, BookOnDevice(book))
            opening = started
            val read =
                coroutineScope {
                    val catalog = async { observeAudiobook(book.libraryId, book.id).first() }
                    val detail = async { observeAudiobookDetail(book.libraryId, book.id).first() }
                    val progress = async { observeBookProgress(book.id).first() }
                    val bookmarks = async { observeBookmarks(book.id).first() }
                    val downloads = async { observeBookDownloads(book.id).first() }
                    BookOnDevice(
                        audiobook = catalog.await() ?: book,
                        isRead = true,
                        detail = detail.await(),
                        progress = progress.await(),
                        bookmarks = bookmarks.await(),
                        downloads = downloads.await(),
                    )
                }
            // a book opened meanwhile is the one its page takes
            if (opening === started) opening = Opening(book.libraryId, book.id, read)
        }

        /** What [read] has of the book, for the page opening on it: taken once, and null for any other book. */
        internal fun take(
            libraryId: String,
            audiobookId: String,
        ): BookOnDevice? {
            val current = opening ?: return null
            if (current.libraryId != libraryId || current.audiobookId != audiobookId) return null
            opening = null
            return current.book
        }
    }
