package org.evoionosp.abstrak.presentation.bookdetails
import androidx.annotation.StringRes
import androidx.compose.material3.SnackbarDuration
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookChapter
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookTrack
import org.evoionosp.abstrak.domain.audiobook.playback.PlaybackPositionCalculator
import org.evoionosp.abstrak.domain.audiobook.usecase.FetchPlaybackProgressUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.ObserveAudiobookDetailUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.ObserveContinueListeningUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.RefreshAudiobookDetailUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.SetBookPositionUseCase
import org.evoionosp.abstrak.domain.bookmark.model.Bookmark
import org.evoionosp.abstrak.domain.download.DownloadScopeCalculator
import org.evoionosp.abstrak.domain.download.model.TrackDownload
import org.evoionosp.abstrak.domain.download.usecase.CancelBookDownloadUseCase
import org.evoionosp.abstrak.domain.download.usecase.CancelChapterDownloadUseCase
import org.evoionosp.abstrak.domain.download.usecase.DeleteBookDownloadUseCase
import org.evoionosp.abstrak.domain.download.usecase.DeleteChapterDownloadUseCase
import org.evoionosp.abstrak.domain.download.usecase.DownloadBookUseCase
import org.evoionosp.abstrak.domain.download.usecase.DownloadChapterUseCase
import org.evoionosp.abstrak.domain.download.usecase.ObserveBookDownloadsUseCase
import org.evoionosp.abstrak.domain.session.usecase.GetValidSessionUseCase
import org.evoionosp.abstrak.domain.time.WallClock
import org.evoionosp.abstrak.playback.PlaybackConnection
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.navigation.BOOK_DETAILS_ARG_AUDIOBOOK_ID
import org.evoionosp.abstrak.presentation.navigation.BOOK_DETAILS_ARG_LIBRARY_ID
import org.evoionosp.abstrak.presentation.ui.bookmark.BookmarkInteractions
import org.evoionosp.abstrak.presentation.ui.download.DownloadUiState
import org.evoionosp.abstrak.presentation.ui.message.SnackbarAction
import org.evoionosp.abstrak.presentation.ui.message.SnackbarController
import org.evoionosp.abstrak.presentation.ui.message.SnackbarMessage
import org.evoionosp.abstrak.presentation.ui.message.UiText

sealed interface DeleteDownloadTarget {
    val name: String
    val bytes: Long

    data class Chapter(
        val index: Int,
        override val name: String,
        override val bytes: Long,
    ) : DeleteDownloadTarget

    data class Book(
        override val name: String,
        override val bytes: Long,
    ) : DeleteDownloadTarget
}

/** What the server says about a book beyond its title and author. */
data class BookInfo(
    val description: String? = null,
    val subtitle: String? = null,
    val narrators: List<String> = emptyList(),
    val seriesName: String? = null,
    val seriesSequence: String? = null,
    val genres: List<String> = emptyList(),
    val publishedYear: String? = null,
    val language: String? = null,
    /** The book's audio files together, in bytes. */
    val sizeBytes: Long? = null,
)

data class BookDetailsUiState(
    val audiobook: Audiobook? = null,
    val info: BookInfo = BookInfo(),
    val chapters: List<AudiobookChapter> = emptyList(),
    val bookmarks: List<Bookmark> = emptyList(),
    val progressSeconds: Double = 0.0,
    val isFinished: Boolean = false,
    /** When the book was finished, Unix epoch milliseconds, if it is and that's known. */
    val finishedAtMillis: Long? = null,
    /** Whether this book is the one loaded in the player. */
    val isPlayingBook: Boolean = false,
    val currentChapterIndex: Int = -1,
    val totalSeconds: Double = 0.0,
    val chapterDownloads: List<DownloadUiState> = emptyList(),
    val bookDownload: DownloadUiState = DownloadUiState(),
    val pendingDelete: DeleteDownloadTarget? = null,
    val pendingChapterSwitch: AudiobookChapter? = null,
    /** A bookmark to play from once the listener confirms leaving their place. */
    val pendingBookmarkJump: Bookmark? = null,
    /** The bookmark whose rename dialog is open. */
    val bookmarkToRename: Bookmark? = null,
) {
    val bookProgress: Float =
        when {
            isFinished -> 1f
            totalSeconds > 0 -> (progressSeconds / totalSeconds).toFloat().coerceIn(0f, 1f)
            else -> 0f
        }
    val hasProgress: Boolean = progressSeconds > 0 && !isFinished
    val secondsLeft: Double? =
        totalSeconds
            .takeIf {
                it > 0 && !isFinished
            }?.let { (it - progressSeconds).coerceAtLeast(0.0) }
}

internal fun resolveDetailsProgress(
    isPlayingBook: Boolean,
    livePositionSeconds: Double,
    savedProgressSeconds: Double,
): Double = if (isPlayingBook) livePositionSeconds else savedProgressSeconds

@HiltViewModel
class BookDetailsViewModel
    @Inject
    constructor(
        savedStateHandle: SavedStateHandle,
        private val playbackConnection: PlaybackConnection,
        private val observeAudiobookDetail: ObserveAudiobookDetailUseCase,
        private val refreshAudiobookDetail: RefreshAudiobookDetailUseCase,
        private val fetchPlaybackProgress: FetchPlaybackProgressUseCase,
        private val observeContinueListening: ObserveContinueListeningUseCase,
        private val getValidSessionUseCase: GetValidSessionUseCase,
        private val observeBookDownloads: ObserveBookDownloadsUseCase,
        private val downloadBook: DownloadBookUseCase,
        private val downloadChapter: DownloadChapterUseCase,
        private val cancelBookDownload: CancelBookDownloadUseCase,
        private val cancelChapterDownload: CancelChapterDownloadUseCase,
        private val deleteBookDownload: DeleteBookDownloadUseCase,
        private val deleteChapterDownload: DeleteChapterDownloadUseCase,
        private val scopeCalculator: DownloadScopeCalculator,
        private val setBookPosition: SetBookPositionUseCase,
        private val bookmarkInteractions: BookmarkInteractions,
        private val snackbar: SnackbarController,
        private val clock: WallClock,
        private val positionCalculator: PlaybackPositionCalculator = PlaybackPositionCalculator(),
    ) : ViewModel() {
        private val libraryId: String = checkNotNull(savedStateHandle[BOOK_DETAILS_ARG_LIBRARY_ID])
        private val audiobookId: String = checkNotNull(savedStateHandle[BOOK_DETAILS_ARG_AUDIOBOOK_ID])
        private val book = MutableStateFlow<Audiobook?>(null)
        private val chapters = MutableStateFlow<List<AudiobookChapter>>(emptyList())
        private val tracks = MutableStateFlow<List<AudiobookTrack>>(emptyList())
        private val downloads = observeBookDownloads(audiobookId)
        private val savedProgress = MutableStateFlow(0.0)
        private val totalSeconds = MutableStateFlow(0.0)
        private val isFinished = MutableStateFlow(false)
        private val finishedAt = MutableStateFlow<Long?>(null)
        private val pendingDelete = MutableStateFlow<DeleteDownloadTarget?>(null)
        private val pendingChapterSwitch = MutableStateFlow<AudiobookChapter?>(null)
        private val info = MutableStateFlow(BookInfo())
        private val pendingBookmarkJump = MutableStateFlow<Bookmark?>(null)
        private val bookmarkToRename = MutableStateFlow<Bookmark?>(null)

        private data class Extras(
            val info: BookInfo,
            val bookmarks: List<Bookmark>,
            val pendingChapterSwitch: AudiobookChapter?,
            val pendingBookmarkJump: Bookmark?,
            val bookmarkToRename: Bookmark?,
            val finishedAtMillis: Long?,
        )

        private val jumps =
            combine(pendingChapterSwitch, pendingBookmarkJump) { chapter, bookmark ->
                chapter to
                    bookmark
            }

        private val extras =
            combine(
                info,
                bookmarkInteractions.observe(audiobookId),
                jumps,
                bookmarkToRename,
                finishedAt,
            ) { bookInfo, bookmarkList, (chapterSwitch, bookmarkJump), renaming, finishedAtMillis ->
                Extras(
                    info = bookInfo,
                    bookmarks = bookmarkList,
                    pendingChapterSwitch = chapterSwitch,
                    pendingBookmarkJump = bookmarkJump,
                    finishedAtMillis = finishedAtMillis,
                    // a bookmark deleted meanwhile, here or elsewhere, has nothing left to rename
                    bookmarkToRename =
                        renaming?.takeIf { target ->
                            bookmarkList.any {
                                it.timeSeconds ==
                                    target.timeSeconds
                            }
                        },
                )
            }
        private val _events = MutableSharedFlow<BookDetailsUiEvent>(extraBufferCapacity = 1)
        val events: SharedFlow<BookDetailsUiEvent> = _events.asSharedFlow()
        private var loadJob: Job? = null

        private data class DownloadInputs(
            val tracks: List<AudiobookTrack>,
            val downloads: List<TrackDownload>,
            val totalSeconds: Double,
            val isFinished: Boolean,
            val pendingDelete: DeleteDownloadTarget?,
        )

        private val downloadInputs: StateFlow<DownloadInputs> =
            combine(
                tracks,
                downloads,
                totalSeconds,
                isFinished,
                pendingDelete,
            ) { trackList, downloadList, total, finished, deleteTarget ->
                DownloadInputs(trackList, downloadList, total, finished, deleteTarget)
            }.stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(5_000),
                DownloadInputs(emptyList(), emptyList(), 0.0, false, null),
            )
        val uiState: StateFlow<BookDetailsUiState> =
            combine(
                playbackConnection.playbackState,
                book,
                chapters,
                savedProgress,
                downloadInputs,
            ) { playback, book, chapterList, saved, inputs ->
                val isPlayingBook = book != null && playback.audiobook?.id == book.id
                val progress =
                    resolveDetailsProgress(
                        isPlayingBook,
                        playback.currentBookPositionSeconds,
                        saved,
                    )
                BookDetailsUiState(
                    audiobook = book,
                    chapters = chapterList,
                    progressSeconds = progress,
                    // while the player has the book, its live position is the truth, even for one played again
                    isFinished = inputs.isFinished && !isPlayingBook,
                    isPlayingBook = isPlayingBook,
                    currentChapterIndex = positionCalculator.chapterIndexAt(progress, chapterList),
                    totalSeconds = inputs.totalSeconds,
                    chapterDownloads =
                        chapterDownloadUiStates(
                            chapters = chapterList,
                            tracks = inputs.tracks,
                            downloads = inputs.downloads,
                            totalSeconds = inputs.totalSeconds,
                            calculator = scopeCalculator,
                        ),
                    bookDownload =
                        bookDownloadUiState(
                            chapters = chapterList,
                            tracks = inputs.tracks,
                            downloads = inputs.downloads,
                            positionSeconds = progress,
                            isFinished = inputs.isFinished,
                            calculator = scopeCalculator,
                        ),
                    pendingDelete = inputs.pendingDelete,
                )
            }.combine(extras) { state, extra ->
                state.copy(
                    info = extra.info,
                    bookmarks = extra.bookmarks,
                    pendingChapterSwitch = extra.pendingChapterSwitch,
                    pendingBookmarkJump = extra.pendingBookmarkJump,
                    bookmarkToRename = extra.bookmarkToRename,
                    finishedAtMillis = extra.finishedAtMillis.takeIf { state.isFinished },
                )
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BookDetailsUiState())

        init {
            loadBook()
        }

        fun playBook() {
            val book = book.value ?: return
            if (playbackConnection.playbackState.value.audiobook
                    ?.id == book.id
            ) {
                playbackConnection.play()
            } else if (uiState.value.isFinished) {
                // Listen again
                playbackConnection.playAudiobook(book, startPositionSeconds = 0.0)
            } else {
                val progress = uiState.value.progressSeconds.takeIf { it > 0 }
                playbackConnection.playAudiobook(book.copy(progressSeconds = progress))
            }
            _events.tryEmit(BookDetailsUiEvent.OpenPlayer)
        }

        fun playChapter(chapter: AudiobookChapter) {
            val state = uiState.value
            when {
                chapter == state.chapters.getOrNull(state.currentChapterIndex) -> playBook()
                state.progressSeconds > 0 -> pendingChapterSwitch.value = chapter
                else -> startChapter(chapter)
            }
        }

        fun confirmChapterSwitch() {
            val chapter = pendingChapterSwitch.value ?: return
            pendingChapterSwitch.value = null
            startChapter(chapter)
        }

        fun dismissChapterSwitch() {
            pendingChapterSwitch.value = null
        }

        private fun startChapter(chapter: AudiobookChapter) {
            startAt(chapter.startInSeconds.toDouble())
        }

        /** Plays from a bookmark, asking first when that would leave the listener's place. */
        fun playBookmark(bookmark: Bookmark) {
            if (uiState.value.progressSeconds > 0) {
                pendingBookmarkJump.value = bookmark
            } else {
                startAt(bookmark.timeSeconds)
            }
        }

        fun confirmBookmarkJump() {
            val bookmark = pendingBookmarkJump.value ?: return
            pendingBookmarkJump.value = null
            startAt(bookmark.timeSeconds)
        }

        fun dismissBookmarkJump() {
            pendingBookmarkJump.value = null
        }

        fun requestRenameBookmark(bookmark: Bookmark?) {
            bookmarkToRename.value = bookmark
        }

        fun renameBookmark(
            bookmark: Bookmark,
            title: String,
        ) {
            bookmarkToRename.value = null
            viewModelScope.launch { bookmarkInteractions.rename(bookmark, title) }
        }

        /** Deletes a bookmark, with Undo on the snackbar. */
        fun deleteBookmark(bookmark: Bookmark) {
            viewModelScope.launch {
                bookmarkInteractions.delete(bookmark)
                snackbar.show(
                    SnackbarMessage(
                        text = UiText.Resource(R.string.bookmark_deleted),
                        duration = SnackbarDuration.Long,
                        action =
                            SnackbarAction(UiText.Resource(R.string.bookmark_undo)) {
                                viewModelScope.launch { bookmarkInteractions.restore(bookmark) }
                            },
                    ),
                )
            }
        }

        /** Marks the book finished, with Undo on the snackbar. Stops it first if the player has it. */
        fun markFinished() {
            val book = book.value ?: return
            val total = totalSeconds.value.takeIf { it > 0 } ?: return
            val previous = currentPlace()
            val now = clock.nowMillis()
            stopIfLoaded(book.id)
            showPlace(Place(positionSeconds = 0.0, isFinished = true, finishedAtMillis = now))
            viewModelScope.launch {
                setBookPosition(
                    libraryId,
                    book.id,
                    positionSeconds = total,
                    totalSeconds = total,
                    finishedAtMillis = now,
                )
                offerUndo(R.string.book_details_marked_finished, previous)
            }
        }

        /**
         * Puts the book back at its start, not finished: Reset progress, or Mark not finished for a
         * finished book. Undo is on the snackbar; the player stops first if it has the book.
         */
        fun resetProgress() {
            val book = book.value ?: return
            val previous = currentPlace()
            stopIfLoaded(book.id)
            showPlace(Place(positionSeconds = 0.0, isFinished = false, finishedAtMillis = null))
            val total = totalSeconds.value.takeIf { it > 0 }
            val message =
                if (previous.isFinished) {
                    R.string.book_details_marked_not_finished
                } else {
                    R.string.book_details_progress_reset
                }
            viewModelScope.launch {
                setBookPosition(libraryId, book.id, positionSeconds = 0.0, totalSeconds = total)
                offerUndo(message, previous)
            }
        }

        private data class Place(
            val positionSeconds: Double,
            val isFinished: Boolean,
            val finishedAtMillis: Long?,
        )

        private fun currentPlace(): Place =
            uiState.value.let {
                Place(
                    positionSeconds = if (it.isFinished) 0.0 else it.progressSeconds,
                    isFinished = it.isFinished,
                    finishedAtMillis = it.finishedAtMillis,
                )
            }

        private fun showPlace(place: Place) {
            // the date first, so a book showing finished never shows it without its date
            finishedAt.value = place.finishedAtMillis
            savedProgress.value = place.positionSeconds
            isFinished.value = place.isFinished
        }

        private fun stopIfLoaded(audiobookId: String) {
            if (playbackConnection.playbackState.value.audiobook
                    ?.id == audiobookId
            ) {
                playbackConnection.stopWithoutSaving()
            }
        }

        private fun offerUndo(
            @StringRes message: Int,
            previous: Place,
        ) {
            snackbar.show(
                SnackbarMessage(
                    text = UiText.Resource(message),
                    duration = SnackbarDuration.Long,
                    action = SnackbarAction(UiText.Resource(R.string.bookmark_undo)) { restorePlace(previous) },
                ),
            )
        }

        private fun restorePlace(place: Place) {
            val book = book.value ?: return
            val total = totalSeconds.value.takeIf { it > 0 }
            stopIfLoaded(book.id)
            showPlace(place)
            viewModelScope.launch {
                val position = if (place.isFinished && total != null) total else place.positionSeconds
                setBookPosition(
                    libraryId,
                    book.id,
                    positionSeconds = position,
                    totalSeconds = total,
                    finishedAtMillis = place.finishedAtMillis.takeIf { place.isFinished },
                )
            }
        }

        private fun startAt(startSeconds: Double) {
            val book = book.value ?: return
            if (playbackConnection.playbackState.value.audiobook
                    ?.id == book.id
            ) {
                playbackConnection.seekToBookSeconds(startSeconds)
                playbackConnection.play()
            } else {
                playbackConnection.playAudiobook(book, startPositionSeconds = startSeconds)
            }
            _events.tryEmit(BookDetailsUiEvent.OpenPlayer)
        }

        fun downloadBook() {
            val book = book.value ?: return
            viewModelScope.launch {
                downloadBook(
                    libraryId = libraryId,
                    audiobookId = book.id,
                    positionSeconds = uiState.value.progressSeconds,
                    isFinished = isFinished.value,
                )
            }
        }

        fun cancelBookDownload() {
            val book = book.value ?: return
            viewModelScope.launch {
                cancelBookDownload(book.id)
            }
        }

        fun downloadChapter(index: Int) {
            val book = book.value ?: return
            viewModelScope.launch {
                downloadChapter(
                    libraryId = libraryId,
                    audiobookId = book.id,
                    chapterIndex = index,
                )
            }
        }

        fun cancelChapterDownload(index: Int) {
            val book = book.value ?: return
            viewModelScope.launch {
                cancelChapterDownload(
                    libraryId = libraryId,
                    audiobookId = book.id,
                    chapterIndex = index,
                )
            }
        }

        fun requestDeleteChapter(index: Int) {
            val chapter = chapters.value.getOrNull(index) ?: return
            val bytes =
                uiState.value.chapterDownloads
                    .getOrNull(index)
                    ?.downloadedBytes
                    ?: 0L
            pendingDelete.value = DeleteDownloadTarget.Chapter(index, chapter.title, bytes)
        }

        fun requestDeleteBook() {
            val book = book.value ?: return
            pendingDelete.value =
                DeleteDownloadTarget.Book(book.title, uiState.value.bookDownload.downloadedBytes)
        }

        fun confirmDelete() {
            val book = book.value ?: return
            val target = pendingDelete.value ?: return
            when (target) {
                is DeleteDownloadTarget.Chapter -> {
                    viewModelScope.launch {
                        deleteChapterDownload(
                            libraryId = libraryId,
                            audiobookId = book.id,
                            chapterIndex = target.index,
                        )
                        pendingDelete.value = null
                    }
                }

                is DeleteDownloadTarget.Book -> {
                    viewModelScope.launch {
                        deleteBookDownload(book.id)
                        pendingDelete.value = null
                    }
                }
            }
        }

        fun dismissDelete() {
            pendingDelete.value = null
        }

        private fun loadBook() {
            loadJob?.cancel()
            chapters.value = emptyList()
            loadJob =
                viewModelScope.launch {
                    launch {
                        observeAudiobookDetail(libraryId, audiobookId)
                            .collect { detail ->
                                if (detail != null) {
                                    book.value = detail.audiobook
                                    info.value =
                                        BookInfo(
                                            description = detail.description,
                                            subtitle = detail.subtitle,
                                            narrators = detail.narrators,
                                            seriesName = detail.seriesName,
                                            seriesSequence = detail.seriesSequence,
                                            genres = detail.genres,
                                            publishedYear = detail.publishedYear,
                                            language = detail.language,
                                            sizeBytes = detail.sizeBytes,
                                        )
                                    chapters.value = detail.chapters
                                    tracks.value = detail.tracks
                                    val total =
                                        scopeCalculator.totalDurationSeconds(
                                            tracks = detail.tracks,
                                            declaredDurationSeconds = detail.audiobook.durationInSeconds,
                                        )
                                    if (total != null && total > 0) {
                                        totalSeconds.update { total }
                                    }
                                }
                            }
                    }
                    observeContinueListening(libraryId)
                        .first()
                        .firstOrNull { it.id == audiobookId }
                        ?.progressSeconds
                        ?.let { cached -> savedProgress.update { cached } }
                    val session = getValidSessionUseCase() ?: return@launch
                    launch { bookmarkInteractions.refresh() }
                    refreshAudiobookDetail(
                        baseUrl = session.baseUrl,
                        accessToken = session.accessToken,
                        libraryId = libraryId,
                        audiobookId = audiobookId,
                    )
                    val progress =
                        fetchPlaybackProgress(
                            baseUrl = session.baseUrl,
                            accessToken = session.accessToken,
                            audiobookId = audiobookId,
                        )
                    val resume = progress?.resumeSeconds
                    if (progress != null && resume != null) {
                        savedProgress.update { resume }
                        isFinished.update { progress.isFinished }
                        finishedAt.update { null }
                        if (totalSeconds.value <= 0) {
                            totalSeconds.update { progress.durationSeconds ?: 0.0 }
                        }
                    } else if (progress != null) {
                        savedProgress.update { 0.0 }
                        isFinished.update { progress.isFinished }
                        finishedAt.update { progress.finishedAtMillis.takeIf { progress.isFinished } }
                    }
                }
        }
    }
