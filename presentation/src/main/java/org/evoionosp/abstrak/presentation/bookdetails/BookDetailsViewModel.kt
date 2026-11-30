package org.evoionosp.abstrak.presentation.bookdetails
import androidx.annotation.StringRes
import androidx.compose.material3.SnackbarDuration
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import javax.inject.Named
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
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
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.evoionosp.abstrak.domain.audiobook.playback.PlaybackPositionCalculator
import org.evoionosp.abstrak.domain.audiobook.playback.ProgressMerge
import org.evoionosp.abstrak.domain.audiobook.usecase.FetchPlaybackProgressUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.ObserveAudiobookDetailUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.ObserveContinueListeningUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.ProgressSaveResult
import org.evoionosp.abstrak.domain.audiobook.usecase.RefreshAudiobookDetailUseCase
import org.evoionosp.abstrak.domain.bookmark.model.Bookmark
import org.evoionosp.abstrak.domain.download.DownloadScopeCalculator
import org.evoionosp.abstrak.domain.download.model.TrackDownload
import org.evoionosp.abstrak.domain.download.usecase.CancelBookDownloadUseCase
import org.evoionosp.abstrak.domain.download.usecase.DeleteBookDownloadUseCase
import org.evoionosp.abstrak.domain.download.usecase.DownloadBookUseCase
import org.evoionosp.abstrak.domain.library.model.DomainResult
import org.evoionosp.abstrak.domain.session.usecase.GetValidSessionUseCase
import org.evoionosp.abstrak.domain.time.WallClock
import org.evoionosp.abstrak.playback.PlaybackConnection
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.navigation.BOOK_DETAILS_ARG_AUDIOBOOK_ID
import org.evoionosp.abstrak.presentation.navigation.BOOK_DETAILS_ARG_LIBRARY_ID
import org.evoionosp.abstrak.presentation.ui.book.BookPlace
import org.evoionosp.abstrak.presentation.ui.book.BookPlaceEditor
import org.evoionosp.abstrak.presentation.ui.book.PlayFrom
import org.evoionosp.abstrak.presentation.ui.book.PlayFromConfirmation
import org.evoionosp.abstrak.presentation.ui.bookmark.BookmarkInteractions
import org.evoionosp.abstrak.presentation.ui.bookmark.BookmarkListController
import org.evoionosp.abstrak.presentation.ui.download.ChapterDownloadAction
import org.evoionosp.abstrak.presentation.ui.download.ChapterDownloadBook
import org.evoionosp.abstrak.presentation.ui.download.ChapterDownloads
import org.evoionosp.abstrak.presentation.ui.download.DeleteDownloadTarget
import org.evoionosp.abstrak.presentation.ui.download.DownloadUiState
import org.evoionosp.abstrak.presentation.ui.message.SnackbarAction
import org.evoionosp.abstrak.presentation.ui.message.SnackbarController
import org.evoionosp.abstrak.presentation.ui.message.SnackbarMessage
import org.evoionosp.abstrak.presentation.ui.message.UiText
import org.evoionosp.abstrak.presentation.ui.model.creditedAuthorNames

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
    /** What the book takes on the server, in bytes: its audio files, and its ebook file if it has one. */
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
    /** Whether this book is playing now. */
    val isPlaying: Boolean = false,
    val currentChapterIndex: Int = -1,
    val totalSeconds: Double = 0.0,
    val chapterDownloads: List<DownloadUiState> = emptyList(),
    val bookDownload: DownloadUiState = DownloadUiState(),
    val pendingDelete: DeleteDownloadTarget? = null,
    /** A chapter or bookmark to play from once the listener confirms leaving their place. */
    val pendingPlayFrom: PlayFrom? = null,
    /** The bookmark whose rename dialog is open. */
    val bookmarkToRename: Bookmark? = null,
    /** Nothing to show: the book isn't on the device yet, and the server couldn't send it. */
    val loadFailed: Boolean = false,
) {
    val bookProgress: Float =
        when {
            isFinished -> 1f
            totalSeconds > 0 -> (progressSeconds / totalSeconds).toFloat().coerceIn(0f, 1f)
            else -> 0f
        }
    val hasProgress: Boolean = progressSeconds > 0 && !isFinished

    /** Who wrote the book, one name each, for its credits; none when the server names no author. */
    val authors: List<String> = audiobook?.author?.creditedAuthorNames().orEmpty()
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
        private val chapterDownloads: ChapterDownloads,
        private val downloadBook: DownloadBookUseCase,
        private val cancelBookDownload: CancelBookDownloadUseCase,
        private val deleteBookDownload: DeleteBookDownloadUseCase,
        private val scopeCalculator: DownloadScopeCalculator,
        private val placeEditor: BookPlaceEditor,
        @param:Named("application_scope") private val appScope: CoroutineScope,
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
        private val downloads = chapterDownloads.observe(audiobookId)
        private val savedProgress = MutableStateFlow(0.0)
        private val totalSeconds = MutableStateFlow(0.0)
        private val isFinished = MutableStateFlow(false)
        private val finishedAt = MutableStateFlow<Long?>(null)
        private val pendingDelete = MutableStateFlow<DeleteDownloadTarget?>(null)
        private val loadFailed = MutableStateFlow(false)

        /** Counts the page's own changes to where the book is, so a fetch sent before one can't undo it. */
        private var localEdits = 0

        /**
         * The page's change to where the book is that stands now, dated when it was made: a fetch made
         * after it replaces it only with something newer, so a server record from before the change,
         * read while the change's save still waited to be queued, can't undo it here.
         */
        private var localEdit: PlaybackProgress? = null
        private val playFrom = PlayFromConfirmation()
        private val info = MutableStateFlow(BookInfo())
        private val bookmarkList = BookmarkListController(bookmarkInteractions, viewModelScope, undoScope = appScope)

        /** What renaming or deleting a bookmark says, shown in the bookmarks sheet while it's open. */
        val bookmarkMessages: Flow<SnackbarMessage> = bookmarkList.messages

        private data class Extras(
            val info: BookInfo,
            val bookmarks: List<Bookmark>,
            val pendingPlayFrom: PlayFrom?,
            val bookmarkToRename: Bookmark?,
            val finishedAtMillis: Long?,
            val loadFailed: Boolean,
        )

        private val extras =
            combine(
                info,
                bookmarkList.withRenaming(bookmarkInteractions.observe(audiobookId)),
                playFrom.target,
                combine(finishedAt, loadFailed, ::Pair),
            ) { bookInfo, bookmarkState, playFromTarget, (finishedAtMillis, failed) ->
                Extras(
                    info = bookInfo,
                    bookmarks = bookmarkState.bookmarks,
                    pendingPlayFrom = playFromTarget,
                    finishedAtMillis = finishedAtMillis,
                    bookmarkToRename = bookmarkState.toRename,
                    loadFailed = failed,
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
            val chapterStates: List<DownloadUiState> = emptyList(),
        )

        // computed when the chapters, tracks or downloads change, not on every playback tick
        private val chapterDownloadStates: Flow<List<DownloadUiState>> =
            combine(chapters, tracks, downloads, totalSeconds) { chapterList, trackList, downloadList, total ->
                chapterDownloads.states(chapterList, trackList, downloadList, total)
            }

        private val downloadInputs: StateFlow<DownloadInputs> =
            combine(
                tracks,
                downloads,
                totalSeconds,
                isFinished,
                pendingDelete,
            ) { trackList, downloadList, total, finished, deleteTarget ->
                DownloadInputs(trackList, downloadList, total, finished, deleteTarget)
            }.combine(chapterDownloadStates) { inputs, states -> inputs.copy(chapterStates = states) }
                .stateIn(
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
                    isPlaying = isPlayingBook && playback.isPlaying,
                    currentChapterIndex = positionCalculator.chapterIndexAt(progress, chapterList),
                    totalSeconds = inputs.totalSeconds,
                    chapterDownloads = inputs.chapterStates,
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
                    loadFailed = extra.loadFailed && state.audiobook == null,
                    info = extra.info,
                    bookmarks = extra.bookmarks,
                    pendingPlayFrom = extra.pendingPlayFrom,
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

        /**
         * Plays from a chapter, asking first when that would leave the listener's place; their own
         * chapter just continues.
         */
        fun playChapter(chapter: AudiobookChapter) {
            val state = uiState.value
            if (chapter == state.chapters.getOrNull(state.currentChapterIndex)) {
                playBook()
            } else {
                playFrom.request(PlayFrom.Chapter(audiobookId, chapter), state.progressSeconds) { startAt(it.seconds) }
            }
        }

        /** Plays from a bookmark, asking first when that would leave the listener's place. */
        fun playBookmark(bookmark: Bookmark) {
            playFrom.request(PlayFrom.AtBookmark(bookmark), uiState.value.progressSeconds) { startAt(it.seconds) }
        }

        fun confirmPlayFrom() = playFrom.confirm { startAt(it.seconds) }

        fun dismissPlayFrom() = playFrom.dismiss()

        fun requestRenameBookmark(bookmark: Bookmark?) = bookmarkList.requestRename(bookmark)

        fun renameBookmark(
            bookmark: Bookmark,
            title: String,
        ) = bookmarkList.rename(bookmark, title)

        /** Deletes a bookmark, with Undo on the snackbar ([bookmarkMessages]). */
        fun deleteBookmark(bookmark: Bookmark) = bookmarkList.delete(bookmark)

        /** Sends bookmark changes and reads ones made elsewhere (the bookmarks sheet opening). */
        fun refreshBookmarks() = bookmarkList.refresh()

        /** Marks the book finished, with Undo on the snackbar. Stops it first if the player has it. */
        fun markFinished() {
            val book = book.value ?: return
            val total = totalSeconds.value.takeIf { it > 0 } ?: return
            change(
                book.id,
                BookPlace(0.0, isFinished = true, finishedAtMillis = clock.nowMillis()),
                total,
                R.string.book_details_marked_finished,
            )
        }

        /**
         * Puts the book back at its start, not finished: Reset progress, or Mark not finished for a
         * finished book. Undo is on the snackbar; the player stops first if it has the book.
         */
        fun resetProgress() {
            val book = book.value ?: return
            val message =
                if (uiState.value.isFinished) {
                    R.string.book_details_marked_not_finished
                } else {
                    R.string.book_details_progress_reset
                }
            change(book.id, BookPlace(0.0, isFinished = false), totalSeconds.value.takeIf { it > 0 }, message)
        }

        /**
         * Shows [place] at once and saves it through [placeEditor], in the app's scope: leaving the
         * page neither cancels the save nor the Undo, which also runs there and puts the book back
         * where it was, for the same sign-in only. A change, or an Undo, that couldn't be kept goes back,
         * and says so.
         */
        private fun change(
            audiobookId: String,
            place: BookPlace,
            totalSeconds: Double?,
            @StringRes message: Int,
        ) {
            val previous = currentPlace()
            val editBefore = localEdit
            val edit = place.editedAt(clock.nowMillis(), totalSeconds)
            showPlace(place, edit)
            placeEditor.move(libraryId, audiobookId, from = previous, place = place, totalSeconds) { moved ->
                if (moved.result == ProgressSaveResult.NOT_SAVED) {
                    showPlace(previous, editBefore)
                    snackbar.error(R.string.book_details_change_not_saved)
                    return@move
                }
                snackbar.show(
                    SnackbarMessage(
                        text = UiText.Resource(message),
                        duration = SnackbarDuration.Long,
                        action =
                            SnackbarAction(UiText.Resource(R.string.undo)) {
                                showPlace(previous, previous.editedAt(clock.nowMillis(), totalSeconds))
                                // for the sign-in that made the change, or not at all
                                placeEditor.move(
                                    libraryId,
                                    audiobookId,
                                    from = place,
                                    place = previous,
                                    totalSeconds,
                                    signInKey = moved.signInKey,
                                ) { undone ->
                                    if (undone.result == ProgressSaveResult.NOT_SAVED) {
                                        showPlace(place, edit)
                                        snackbar.error(R.string.book_details_undo_not_saved)
                                    }
                                }
                            },
                    ),
                )
            }
        }

        private fun BookPlace.editedAt(
            atMillis: Long,
            totalSeconds: Double?,
        ): PlaybackProgress =
            PlaybackProgress(
                currentTimeSeconds = positionSeconds,
                durationSeconds = totalSeconds,
                isFinished = isFinished,
                lastUpdateMillis = atMillis,
                finishedAtMillis = finishedAtMillis,
            )

        private fun currentPlace(): BookPlace =
            uiState.value.let {
                BookPlace(
                    positionSeconds = if (it.isFinished) 0.0 else it.progressSeconds,
                    isFinished = it.isFinished,
                    finishedAtMillis = it.finishedAtMillis,
                )
            }

        /** Shows [place], the change [edit] stands for (null once none does). */
        private fun showPlace(
            place: BookPlace,
            edit: PlaybackProgress?,
        ) {
            // a fetch already on its way left before this change, so what it brings back is older
            localEdits++
            localEdit = edit
            // the date first, so a book showing finished never shows it without its date
            finishedAt.value = place.finishedAtMillis
            savedProgress.value = place.positionSeconds
            isFinished.value = place.isFinished
        }

        private fun startAt(startSeconds: Double) {
            val book = book.value ?: return
            if (playbackConnection.playbackState.value.audiobook
                    ?.id == book.id
            ) {
                playbackConnection.seekToBookSeconds(startSeconds, expectedAudiobookId = book.id)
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

        /** A chapter's download button in the chapters sheet: a delete asks first. */
        fun onChapterDownload(action: ChapterDownloadAction) {
            val book = book.value ?: return
            val state = uiState.value
            val detail = ChapterDownloadBook(state.chapters, tracks.value, state.totalSeconds, state.chapterDownloads)
            chapterDownloads
                .onAction(viewModelScope, libraryId, book.id, action, detail)
                ?.let { pendingDelete.value = it }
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
                        chapterDownloads.delete(libraryId, book.id, target.index)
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

        /** Tries loading the book again, after it failed. */
        fun retry() = loadBook()

        private fun loadBook() {
            loadJob?.cancel()
            loadFailed.value = false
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
                    val cached = observeAudiobookDetail(libraryId, audiobookId).first() != null
                    val session = getValidSessionUseCase()
                    if (session == null) {
                        loadFailed.value = !cached
                        return@launch
                    }
                    launch { bookmarkInteractions.refresh() }
                    val refreshed =
                        refreshAudiobookDetail(
                            baseUrl = session.baseUrl,
                            accessToken = session.accessToken,
                            libraryId = libraryId,
                            audiobookId = audiobookId,
                        )
                    // with nothing cached, a failed refresh leaves nothing to show: say so, with Retry
                    if (refreshed is DomainResult.Failure && !cached) {
                        loadFailed.value = true
                        return@launch
                    }
                    val editsBeforeFetch = localEdits
                    val progress =
                        fetchPlaybackProgress(
                            baseUrl = session.baseUrl,
                            accessToken = session.accessToken,
                            audiobookId = audiobookId,
                        )
                    // the book was marked finished or reset while the fetch was out: it's older
                    if (localEdits != editsBeforeFetch) return@launch
                    // ...or before it went out, with the change's save not yet queued for it to find:
                    // the server's record from before the change is older than the change
                    val edit = localEdit
                    if (edit != null && progress != null && ProgressMerge.isDeviceNewer(edit, progress)) return@launch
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
