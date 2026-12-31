package org.evoionosp.abstrak.presentation.bookdetails
import androidx.annotation.StringRes
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import javax.inject.Named
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookChapter
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.evoionosp.abstrak.domain.audiobook.playback.PlaybackPositionCalculator
import org.evoionosp.abstrak.domain.audiobook.usecase.ObserveAudiobookDetailUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.ObserveAudiobookUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.ObserveBookProgressUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.RefreshAudiobookDetailUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.RefreshBookProgressUseCase
import org.evoionosp.abstrak.domain.bookmark.model.Bookmark
import org.evoionosp.abstrak.domain.download.model.DownloadStatus
import org.evoionosp.abstrak.domain.download.model.TrackDownload
import org.evoionosp.abstrak.domain.server.ServerReachability
import org.evoionosp.abstrak.domain.time.WallClock
import org.evoionosp.abstrak.playback.PlaybackConnection
import org.evoionosp.abstrak.playback.PlaybackState
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.ui.action.InFlightActions
import org.evoionosp.abstrak.presentation.ui.book.BookPlace
import org.evoionosp.abstrak.presentation.ui.book.BookPlaceEditor
import org.evoionosp.abstrak.presentation.ui.book.PlayFrom
import org.evoionosp.abstrak.presentation.ui.book.PlayFromConfirmation
import org.evoionosp.abstrak.presentation.ui.bookmark.BookmarkInteractions
import org.evoionosp.abstrak.presentation.ui.bookmark.BookmarkListController
import org.evoionosp.abstrak.presentation.ui.bookmark.BookmarkListState
import org.evoionosp.abstrak.presentation.ui.catalog.CatalogAvailabilitySource
import org.evoionosp.abstrak.presentation.ui.download.ChapterDownloadAction
import org.evoionosp.abstrak.presentation.ui.download.ChapterDownloadBook
import org.evoionosp.abstrak.presentation.ui.download.DeleteDownloadTarget
import org.evoionosp.abstrak.presentation.ui.download.DownloadUiState
import org.evoionosp.abstrak.presentation.ui.message.SnackbarController
import org.evoionosp.abstrak.presentation.ui.message.SnackbarMessage

/**
 * One book's page. What it draws comes from the device: the server's answers reach it through there ([BookDetailsLoader]),
 * and so does the listener's place ([BookPlaceOnPage]), but for the player's, which is live.
 */
@HiltViewModel
class BookDetailsViewModel
    @Inject
    constructor(
        savedStateHandle: SavedStateHandle,
        snapshot: BookDetailsSnapshot,
        observeAudiobook: ObserveAudiobookUseCase,
        observeAudiobookDetail: ObserveAudiobookDetailUseCase,
        observeBookProgress: ObserveBookProgressUseCase,
        refreshAudiobookDetail: RefreshAudiobookDetailUseCase,
        refreshBookProgress: RefreshBookProgressUseCase,
        serverReachability: ServerReachability,
        catalogAvailability: CatalogAvailabilitySource,
        private val playbackConnection: PlaybackConnection,
        private val positionCalculator: PlaybackPositionCalculator,
        private val downloads: BookDownloads,
        bookmarkInteractions: BookmarkInteractions,
        placeEditor: BookPlaceEditor,
        snackbar: SnackbarController,
        private val clock: WallClock,
        @Named("application_scope") appScope: CoroutineScope,
    ) : ViewModel() {
        private val libraryId: String = checkNotNull(savedStateHandle[BOOK_DETAILS_ARG_LIBRARY_ID])
        private val audiobookId: String = checkNotNull(savedStateHandle[BOOK_DETAILS_ARG_AUDIOBOOK_ID])

        /** The book as the device had it just before the page opened: the first frame draws it. */
        private val opened: BookOnDevice? = snapshot.take(libraryId, audiobookId)
        private val onDevice: BookOnDevice? = opened?.takeIf { it.isRead }
        private val book = MutableStateFlow(ShownBook(catalogCopy = opened?.audiobook, detail = onDevice?.detail))
        private val place = BookPlaceOnPage(libraryId, audiobookId, placeEditor, snackbar, clock)
        private val actions = InFlightActions<Any>(viewModelScope)
        private val playFrom = PlayFromConfirmation()
        private val pendingDelete = MutableStateFlow<DeleteDownloadTarget?>(null)
        private val bookmarkList = BookmarkListController(bookmarkInteractions, viewModelScope, undoScope = appScope)
        private val bookmarks =
            bookmarkInteractions
                .observe(audiobookId)
                .stateIn(viewModelScope, SharingStarted.Eagerly, onDevice?.bookmarks.orEmpty())
        private val trackDownloads =
            downloads
                .observe(audiobookId)
                .stateIn(viewModelScope, SharingStarted.Eagerly, onDevice?.downloads.orEmpty())
        private val loader =
            BookDetailsLoader(
                scope = viewModelScope,
                book = book,
                reachability = serverReachability,
                availability = catalogAvailability.availability,
                snackbar = snackbar,
                refreshDetail = { refreshAudiobookDetail(libraryId, audiobookId) },
                refreshAlongside = {
                    refreshBookmarks()
                    viewModelScope.launch { refreshBookProgress(audiobookId) }
                },
                isBookRead = onDevice != null,
            )
        private val _events = MutableSharedFlow<BookDetailsUiEvent>(extraBufferCapacity = 1)
        val events: SharedFlow<BookDetailsUiEvent> = _events.asSharedFlow()

        /** What renaming or deleting a bookmark says, shown in the bookmarks sheet while it's open. */
        val bookmarkMessages: Flow<SnackbarMessage> = bookmarkList.messages

        /** What a chapter's download couldn't do, shown in the chapters sheet while it's open. */
        val chapterDownloadMessages: Flow<SnackbarMessage> = downloads.byChapter.messages

        init {
            // the record as the page's own read will show it, before the state it opens on is made
            onDevice?.let { showRecord(it.progress) }
        }

        /** The book's downloads, with what each chapter's button shows of them. */
        private data class ShownDownloads(
            val tracks: List<TrackDownload>,
            val byChapter: List<DownloadUiState>,
        )

        /** What the page asks or does, over the book it shows. */
        private data class PageWork(
            val bookmarks: BookmarkListState,
            val playFrom: PlayFrom?,
            val pendingDelete: DeleteDownloadTarget?,
            val running: Set<Any>,
            val load: DetailsLoad,
        )

        // worked out when the book or its downloads change, not on every playback tick
        private val shownDownloads: StateFlow<ShownDownloads> =
            combine(book, trackDownloads, ::downloadsOf)
                .stateIn(viewModelScope, SharingStarted.Eagerly, downloadsOf(book.value, trackDownloads.value))

        /** What the page opens on: the device's copy of the book, never an empty page while there is one. */
        val uiState: StateFlow<BookDetailsUiState> =
            combine(
                playbackConnection.playbackState,
                book,
                place.place,
                shownDownloads,
                combine(
                    bookmarkList.withRenaming(bookmarks),
                    playFrom.target,
                    pendingDelete,
                    actions.running,
                    loader.load,
                    ::PageWork,
                ),
                ::stateOf,
            ).stateIn(viewModelScope, SharingStarted.Eagerly, openedState())

        init {
            loader.start()
            viewModelScope.launch {
                observeAudiobook(libraryId, audiobookId).filterNotNull().collect(::showCatalogCopy)
            }
            viewModelScope.launch {
                observeAudiobookDetail(libraryId, audiobookId).filterNotNull().collect { detail ->
                    book.update { it.copy(detail = detail) }
                }
            }
            viewModelScope.launch { observeBookProgress(audiobookId).collect(::showRecord) }
        }

        /** The first frame's state, as the page's reads that follow will make it. */
        private fun openedState(): BookDetailsUiState =
            stateOf(
                playbackConnection.playbackState.value,
                book.value,
                place.place.value,
                shownDownloads.value,
                PageWork(
                    BookmarkListState(bookmarks.value),
                    playFrom.target.value,
                    pendingDelete.value,
                    actions.running.value,
                    loader.load.value,
                ),
            )

        private fun downloadsOf(
            book: ShownBook,
            tracks: List<TrackDownload>,
        ): ShownDownloads =
            ShownDownloads(
                tracks = tracks,
                byChapter =
                    downloads.byChapter.states(
                        book.detail?.chapters.orEmpty(),
                        book.detail?.tracks.orEmpty(),
                        tracks,
                        book.totalSeconds,
                    ),
            )

        private fun stateOf(
            playback: PlaybackState,
            book: ShownBook,
            place: ShownPlace,
            shown: ShownDownloads,
            work: PageWork,
        ): BookDetailsUiState {
            val chapters = book.detail?.chapters.orEmpty()
            val isPlayingBook = book.audiobook != null && playback.audiobook?.id == book.audiobook.id
            // the player's live place is the truth, even for a book played again, unless the record is newer, as when
            // the book was finished on another device while it was paused here
            val playerIsNewest = isPlayingBook && playback.placeUpdatedAtMillis >= place.updatedAtMillis
            val progress =
                resolveDetailsProgress(playerIsNewest, playback.currentBookPositionSeconds, place.seconds)
            val isFinished = place.isFinished && !playerIsNewest
            return BookDetailsUiState(
                audiobook = book.audiobook,
                info = book.info,
                chapters = chapters,
                bookmarks = work.bookmarks.bookmarks,
                progressSeconds = progress,
                isFinished = isFinished,
                finishedAtMillis = place.finishedAtMillis.takeIf { isFinished },
                isPlayingBook = isPlayingBook,
                isPlaying = isPlayingBook && playback.isPlaying,
                currentChapterIndex = positionCalculator.chapterIndexAt(progress, chapters),
                totalSeconds = book.totalSeconds,
                chapterDownloads = shown.byChapter,
                bookDownload = downloads.bookState(book.detail, shown.tracks, progress, place.isFinished),
                pendingDelete = work.pendingDelete,
                pendingPlayFrom = work.playFrom,
                bookmarkToRename = work.bookmarks.toRename,
                loadFailed = work.load.hasFailed && book.audiobook == null,
                details =
                    when {
                        book.detail != null -> DetailsState.LOADED
                        work.load.hasFailed -> DetailsState.UNAVAILABLE
                        else -> DetailsState.LOADING
                    },
                isChangingPlace = Work.PLACE_CHANGE in work.running,
                isDeletingDownload = Work.DELETE in work.running,
                offline = work.load.offline,
                hasDownloadedAudio = shown.tracks.any { it.status == DownloadStatus.COMPLETED },
            )
        }

        private fun showCatalogCopy(copy: Audiobook) {
            val previous = book.value.catalogCopy
            book.update { it.copy(catalogCopy = copy) }
            if (previous != null && copy.updatedAtMillis != previous.updatedAtMillis) loader.onCatalogChanged()
        }

        private fun showRecord(record: PlaybackProgress?) {
            if (!place.showRecord(record)) return
            book.update { it.copy(recordedSeconds = record?.durationSeconds?.takeIf { seconds -> seconds > 0 }) }
        }

        fun playBook() {
            val state = uiState.value
            val book = state.audiobook ?: return
            if (!state.canPlay) return
            // a second tap of a double tap on Pause lands on the Continue it turned into
            if (Work.PLAY_PAUSE in actions.running.value) return
            when {
                // Listen again, the player's own place included: a book finished on another device starts over
                state.isFinished -> {
                    playFromPlace(book, seconds = 0.0)
                }

                state.isPlayingBook -> {
                    playbackConnection.play()
                }

                else -> {
                    playbackConnection.playAudiobook(
                        book.copy(progressSeconds = state.progressSeconds.takeIf { it > 0 }),
                    )
                }
            }
            _events.tryEmit(BookDetailsUiEvent.OpenPlayer)
        }

        /** Pauses the book playing here and leaves the page open; its button turns into Continue. */
        fun pause() {
            if (!uiState.value.isPlaying) return
            actions.launch(Work.PLAY_PAUSE, InFlightActions.SETTLE_MILLIS) {
                playbackConnection.pause()
            }
        }

        /** Asks first when that would leave the listener's place; their own chapter just continues. */
        fun playChapter(chapter: AudiobookChapter) {
            val state = uiState.value
            if (chapter == state.chapters.getOrNull(state.currentChapterIndex)) {
                playBook()
            } else {
                val target = PlayFrom.Chapter(audiobookId, chapter, state.chapters.indexOf(chapter))
                playFrom.request(target, state.progressSeconds, ::startAt)
            }
        }

        /** Plays from a bookmark, asking first when that would leave the listener's place. */
        fun playBookmark(bookmark: Bookmark) {
            playFrom.request(PlayFrom.AtBookmark(bookmark), uiState.value.progressSeconds, ::startAt)
        }

        fun confirmPlayFrom() = playFrom.confirm(::startAt)

        fun dismissPlayFrom() = playFrom.dismiss()

        private fun startAt(target: PlayFrom) {
            val state = uiState.value
            val book = state.audiobook ?: return
            if (!state.canPlay) return
            playFromPlace(book, target.seconds)
            _events.tryEmit(BookDetailsUiEvent.OpenPlayer)
        }

        private fun playFromPlace(
            book: Audiobook,
            seconds: Double,
        ) {
            if (uiState.value.isPlayingBook) {
                playbackConnection.seekToBookSeconds(seconds, expectedAudiobookId = book.id)
                playbackConnection.play()
            } else {
                playbackConnection.playAudiobook(book, startPositionSeconds = seconds)
            }
        }

        fun requestRenameBookmark(bookmark: Bookmark?) = bookmarkList.requestRename(bookmark)

        fun renameBookmark(
            bookmark: Bookmark,
            title: String,
        ) = bookmarkList.rename(bookmark, title)

        /** Deletes a bookmark, with Undo on the snackbar ([bookmarkMessages]). */
        fun deleteBookmark(bookmark: Bookmark) = bookmarkList.delete(bookmark)

        /** Sends bookmark changes and reads ones made elsewhere (the bookmarks sheet opening). */
        fun refreshBookmarks() = bookmarkList.refresh()

        /** Marks the book finished, with Undo on the snackbar. Stops it first if the player has it. Not if it's finished. */
        fun markFinished() {
            val state = uiState.value
            if (state.audiobook == null || state.isFinished || state.totalSeconds <= 0) return
            val end = BookPlace(0.0, isFinished = true, finishedAtMillis = clock.nowMillis())
            changePlace(state, end, R.string.book_details_marked_finished)
        }

        /** Reset progress, or Mark not finished for a finished book; with nothing to reset, nothing happens. */
        fun resetProgress() {
            val state = uiState.value
            val isAtItsStart = !state.isFinished && !state.hasProgress
            if (state.audiobook == null || isAtItsStart) return
            val message =
                if (state.isFinished) {
                    R.string.book_details_marked_not_finished
                } else {
                    R.string.book_details_progress_reset
                }
            changePlace(state, BookPlace(0.0, isFinished = false), message)
        }

        /** A change tapped while one saves, or just after, is ignored: its Undo would go back to the first, not before it. */
        private fun changePlace(
            state: BookDetailsUiState,
            to: BookPlace,
            @StringRes message: Int,
        ) {
            val from =
                BookPlace(
                    positionSeconds = if (state.isFinished) 0.0 else state.progressSeconds,
                    isFinished = state.isFinished,
                    finishedAtMillis = state.finishedAtMillis,
                )
            actions.track(Work.PLACE_CHANGE, InFlightActions.SETTLE_MILLIS) {
                place.change(from, to, state.totalSeconds.takeIf { it > 0 }, message)
            }
        }

        /** Download and Cancel share one key: each turns into the other under the finger. */
        fun downloadBook() {
            if (uiState.value.audiobook == null || !uiState.value.canDownload) return
            actions.launch(Work.BOOK_DOWNLOAD, InFlightActions.SETTLE_MILLIS) {
                downloads.download(
                    libraryId = libraryId,
                    audiobookId = audiobookId,
                    positionSeconds = uiState.value.progressSeconds,
                    isFinished = place.place.value.isFinished,
                )
            }
        }

        fun cancelBookDownload() {
            actions.launch(Work.BOOK_DOWNLOAD, InFlightActions.SETTLE_MILLIS) { downloads.cancel(audiobookId) }
        }

        /** A chapter's download button in the chapters sheet: a delete asks first. */
        fun onChapterDownload(action: ChapterDownloadAction) {
            val state = uiState.value
            if (action is ChapterDownloadAction.Download && !state.canDownload) return
            val tracks = book.value.detail?.tracks ?: return
            val book = ChapterDownloadBook(state.chapters, tracks, state.totalSeconds, state.chapterDownloads)
            downloads.byChapter
                .onAction(actions, libraryId, audiobookId, action, book)
                ?.let { pendingDelete.value = it }
        }

        fun requestDeleteBook() {
            val state = uiState.value
            val book = state.audiobook ?: return
            pendingDelete.value = DeleteDownloadTarget.Book(book.title, state.bookDownload.downloadedBytes)
        }

        /** The dialog stays open, showing progress, until the delete is done. */
        fun confirmDelete() {
            val target = pendingDelete.value ?: return
            actions.track(Work.DELETE) {
                downloads.delete(libraryId, audiobookId, target) { pendingDelete.value = null }
            }
        }

        fun dismissDelete() {
            pendingDelete.value = null
        }

        fun retry() = loader.retry()

        private enum class Work {
            PLACE_CHANGE,
            BOOK_DOWNLOAD,
            DELETE,
            PLAY_PAUSE,
        }
    }
