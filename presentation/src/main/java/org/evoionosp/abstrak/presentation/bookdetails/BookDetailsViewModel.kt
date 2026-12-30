package org.evoionosp.abstrak.presentation.bookdetails
import androidx.annotation.StringRes
import androidx.compose.material3.SnackbarDuration
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import javax.inject.Named
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookChapter
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookDetail
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookTrack
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.evoionosp.abstrak.domain.audiobook.playback.PlaybackPositionCalculator
import org.evoionosp.abstrak.domain.audiobook.playback.ProgressMerge
import org.evoionosp.abstrak.domain.audiobook.usecase.FetchPlaybackProgressUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.ObserveAudiobookDetailUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.ObserveAudiobookUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.ObserveBookProgressUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.ProgressSaveResult
import org.evoionosp.abstrak.domain.audiobook.usecase.RefreshAudiobookDetailUseCase
import org.evoionosp.abstrak.domain.bookmark.model.Bookmark
import org.evoionosp.abstrak.domain.download.DownloadScopeCalculator
import org.evoionosp.abstrak.domain.download.model.DownloadStatus
import org.evoionosp.abstrak.domain.download.model.TrackDownload
import org.evoionosp.abstrak.domain.download.usecase.CancelBookDownloadUseCase
import org.evoionosp.abstrak.domain.download.usecase.DeleteBookDownloadUseCase
import org.evoionosp.abstrak.domain.download.usecase.DownloadBookUseCase
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.DomainResult
import org.evoionosp.abstrak.domain.server.AskedByUser
import org.evoionosp.abstrak.domain.server.ServerReachability
import org.evoionosp.abstrak.domain.session.usecase.GetValidSessionUseCase
import org.evoionosp.abstrak.domain.time.WallClock
import org.evoionosp.abstrak.playback.PlaybackConnection
import org.evoionosp.abstrak.playback.PlaybackState
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.navigation.BOOK_DETAILS_ARG_AUDIOBOOK_ID
import org.evoionosp.abstrak.presentation.navigation.BOOK_DETAILS_ARG_LIBRARY_ID
import org.evoionosp.abstrak.presentation.ui.action.InFlightActions
import org.evoionosp.abstrak.presentation.ui.book.BookPlace
import org.evoionosp.abstrak.presentation.ui.book.BookPlaceEditor
import org.evoionosp.abstrak.presentation.ui.book.PlayFrom
import org.evoionosp.abstrak.presentation.ui.book.PlayFromConfirmation
import org.evoionosp.abstrak.presentation.ui.bookmark.BookmarkInteractions
import org.evoionosp.abstrak.presentation.ui.bookmark.BookmarkListController
import org.evoionosp.abstrak.presentation.ui.bookmark.BookmarkListState
import org.evoionosp.abstrak.presentation.ui.catalog.CatalogAvailability
import org.evoionosp.abstrak.presentation.ui.catalog.CatalogAvailabilitySource
import org.evoionosp.abstrak.presentation.ui.download.ChapterDownloadAction
import org.evoionosp.abstrak.presentation.ui.download.ChapterDownloadBook
import org.evoionosp.abstrak.presentation.ui.download.ChapterDownloads
import org.evoionosp.abstrak.presentation.ui.download.DeleteDownloadTarget
import org.evoionosp.abstrak.presentation.ui.download.DownloadUiState
import org.evoionosp.abstrak.presentation.ui.message.ShownErrors
import org.evoionosp.abstrak.presentation.ui.message.SnackbarAction
import org.evoionosp.abstrak.presentation.ui.message.SnackbarController
import org.evoionosp.abstrak.presentation.ui.message.SnackbarMessage
import org.evoionosp.abstrak.presentation.ui.message.UiText
import org.evoionosp.abstrak.presentation.ui.model.creditedAuthorNames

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

/** The book's details: its description, chapters, narrators, series and the rest the catalog doesn't hold. */
enum class DetailsState {
    LOADING,
    LOADED,

    /** Not on the device, and the server couldn't send them. */
    UNAVAILABLE,
}

/** Why the server is out of the page's reach: no connection, or offline mode on. */
enum class Offline {
    NO_CONNECTION,
    OFFLINE_MODE,
}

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
    val isPlaying: Boolean = false,
    val currentChapterIndex: Int = -1,
    val totalSeconds: Double = 0.0,
    val chapterDownloads: List<DownloadUiState> = emptyList(),
    val bookDownload: DownloadUiState = DownloadUiState(),
    val pendingDelete: DeleteDownloadTarget? = null,
    /** A chapter or bookmark to play from once the listener confirms leaving their place. */
    val pendingPlayFrom: PlayFrom? = null,
    val bookmarkToRename: Bookmark? = null,
    /** Nothing to show: the book isn't on the device yet, and the server couldn't send it. */
    val loadFailed: Boolean = false,
    /** Whether the details the server sends for the book are here: until then the page shows the catalog's copy. */
    val details: DetailsState = DetailsState.LOADING,
    /** Mark finished, Reset progress or Mark not finished is saving, or just did: their buttons wait meanwhile. */
    val isChangingPlace: Boolean = false,
    /** The download delete asked about is under way: its dialog shows progress until it's done. */
    val isDeletingDownload: Boolean = false,
    /** Why what needs the server can't be done now; null while it can, and until that's known. */
    val offline: Offline? = null,
    /** Whether some of the book is downloaded and can play, offline too. */
    val hasDownloadedAudio: Boolean = false,
) {
    /** Play, and playing from a chapter or a bookmark: offline, only a book with something downloaded plays. */
    val canPlay: Boolean = offline == null || hasDownloadedAudio

    /** A download needs the server; cancelling or deleting one doesn't. */
    val canDownload: Boolean = offline == null

    val bookProgress: Float =
        when {
            isFinished -> 1f
            totalSeconds > 0 -> (progressSeconds / totalSeconds).toFloat().coerceIn(0f, 1f)
            else -> 0f
        }
    val hasProgress: Boolean = progressSeconds > 0 && !isFinished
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
        private val observeAudiobook: ObserveAudiobookUseCase,
        private val refreshAudiobookDetail: RefreshAudiobookDetailUseCase,
        private val fetchPlaybackProgress: FetchPlaybackProgressUseCase,
        private val observeBookProgress: ObserveBookProgressUseCase,
        private val getValidSessionUseCase: GetValidSessionUseCase,
        private val serverReachability: ServerReachability,
        catalogAvailability: CatalogAvailabilitySource,
        private val chapterDownloads: ChapterDownloads,
        private val downloadBook: DownloadBookUseCase,
        private val cancelBookDownload: CancelBookDownloadUseCase,
        private val deleteBookDownload: DeleteBookDownloadUseCase,
        private val scopeCalculator: DownloadScopeCalculator,
        private val placeEditor: BookPlaceEditor,
        @param:Named("application_scope") private val appScope: CoroutineScope,
        @param:Named("main") private val mainDispatcher: CoroutineDispatcher,
        private val bookmarkInteractions: BookmarkInteractions,
        private val snackbar: SnackbarController,
        private val clock: WallClock,
        snapshot: BookDetailsSnapshot,
        private val positionCalculator: PlaybackPositionCalculator = PlaybackPositionCalculator(),
    ) : ViewModel() {
        private val libraryId: String = checkNotNull(savedStateHandle[BOOK_DETAILS_ARG_LIBRARY_ID])
        private val audiobookId: String = checkNotNull(savedStateHandle[BOOK_DETAILS_ARG_AUDIOBOOK_ID])

        /** The book as the device had it just before the page opened: the first frame draws it. */
        private val opened: BookOnDevice? = snapshot.take(libraryId, audiobookId)
        private val onDevice: BookOnDevice? = opened?.takeIf { it.isRead }
        private var catalogBook = opened?.audiobook
        private val book = MutableStateFlow(catalogBook)
        private val chapters = MutableStateFlow<List<AudiobookChapter>>(emptyList())
        private val tracks = MutableStateFlow<List<AudiobookTrack>>(emptyList())
        private val downloads =
            chapterDownloads
                .observe(
                    audiobookId,
                ).stateIn(viewModelScope, SharingStarted.Eagerly, onDevice?.downloads.orEmpty())
        private val savedProgress = MutableStateFlow(0.0)

        /** When the place [savedProgress] and [isFinished] show is from: the record's lastUpdate, or the page's edit. */
        private val savedPlaceAt = MutableStateFlow(0L)
        private val totalSeconds =
            MutableStateFlow(catalogBook?.durationInSeconds?.takeIf { it > 0 }?.toDouble() ?: 0.0)
        private var detail: AudiobookDetail? = null
        private var detailDuration: Double? = null
        private var recordDuration: Double? = null
        private val isFinished = MutableStateFlow(false)
        private val finishedAt = MutableStateFlow<Long?>(null)
        private val pendingDelete = MutableStateFlow<DeleteDownloadTarget?>(null)
        private val availability = catalogAvailability.availability
        private val offline = MutableStateFlow(availability.value.offline())

        // offline, or with the server out of reach, a book never opened says at once that its details can't come
        private val loadFailed =
            MutableStateFlow(
                onDevice != null &&
                    onDevice.detail == null &&
                    (offline.value != null || serverReachability.isUnreachable()),
            )
        private val hasDetail = MutableStateFlow(false)

        /** The page's current change, dated, so an older record of the book can't replace it. */
        private var localEdit: PlaybackProgress? = null
        private val playFrom = PlayFromConfirmation()
        private val actions = InFlightActions<Any>(viewModelScope)
        private val info = MutableStateFlow(BookInfo())

        init {
            // what the device had, as the page's own reads will show it
            onDevice?.detail?.let(::showDetail)
            onDevice?.let { showRecord(it.progress) }
        }

        private val bookmarkList = BookmarkListController(bookmarkInteractions, viewModelScope, undoScope = appScope)
        private val bookmarks =
            bookmarkInteractions
                .observe(
                    audiobookId,
                ).stateIn(viewModelScope, SharingStarted.Eagerly, onDevice?.bookmarks.orEmpty())

        /** What renaming or deleting a bookmark says, shown in the bookmarks sheet while it's open. */
        val bookmarkMessages: Flow<SnackbarMessage> = bookmarkList.messages

        private data class Extras(
            val info: BookInfo,
            val bookmarks: List<Bookmark>,
            val pendingPlayFrom: PlayFrom?,
            val bookmarkToRename: Bookmark?,
            val finishedAtMillis: Long?,
            val loadFailed: Boolean,
            val details: DetailsState,
            val running: Set<Any>,
            val offline: Offline?,
        )

        private val extras =
            combine(
                info,
                bookmarkList.withRenaming(bookmarks),
                playFrom.target,
                combine(finishedAt, loadFailed, hasDetail, ::Triple),
                combine(actions.running, offline, ::Pair),
            ) { bookInfo, bookmarkState, playFromTarget, (finishedAtMillis, failed, detailed), (running, offlineNow) ->
                extrasOf(
                    bookInfo,
                    bookmarkState,
                    playFromTarget,
                    finishedAtMillis,
                    failed,
                    detailed,
                    running,
                    offlineNow,
                )
            }
        private val _events = MutableSharedFlow<BookDetailsUiEvent>(extraBufferCapacity = 1)
        val events: SharedFlow<BookDetailsUiEvent> = _events.asSharedFlow()
        private var loadJob: Job? = null
        private var catalogChangedDuringLoad = false
        private var recoveredDuringLoad = false
        private var followedInFlightRecovery = false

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
                .stateIn(viewModelScope, SharingStarted.Eagerly, openedDownloadInputs())

        /** The place the device keeps for the book, dated. */
        private data class SavedPlace(
            val seconds: Double,
            val atMillis: Long,
        )

        private val savedPlace = combine(savedProgress, savedPlaceAt, ::SavedPlace)

        /** What the page opens on: the device's copy of the book, never an empty page while there is one. */
        val uiState: StateFlow<BookDetailsUiState> =
            combine(
                playbackConnection.playbackState,
                book,
                chapters,
                savedPlace,
                downloadInputs,
                ::pageState,
            ).combine(extras, ::withExtras)
                .stateIn(viewModelScope, SharingStarted.Eagerly, openedState())

        private fun pageState(
            playback: PlaybackState,
            book: Audiobook?,
            chapterList: List<AudiobookChapter>,
            saved: SavedPlace,
            inputs: DownloadInputs,
        ): BookDetailsUiState {
            val isPlayingBook = book != null && playback.audiobook?.id == book.id
            // the player's live place is the truth, even for a book played again, unless the record is newer, as when
            // the book was finished on another device while it was paused here
            val playerIsNewest = isPlayingBook && playback.placeUpdatedAtMillis >= saved.atMillis
            val progress =
                resolveDetailsProgress(
                    playerIsNewest,
                    playback.currentBookPositionSeconds,
                    saved.seconds,
                )
            return BookDetailsUiState(
                audiobook = book,
                chapters = chapterList,
                progressSeconds = progress,
                isFinished = inputs.isFinished && !playerIsNewest,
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
                hasDownloadedAudio = inputs.downloads.any { it.status == DownloadStatus.COMPLETED },
            )
        }

        private fun withExtras(
            state: BookDetailsUiState,
            extra: Extras,
        ): BookDetailsUiState =
            state.copy(
                loadFailed = extra.loadFailed && state.audiobook == null,
                details = extra.details,
                info = extra.info,
                bookmarks = extra.bookmarks,
                pendingPlayFrom = extra.pendingPlayFrom,
                bookmarkToRename = extra.bookmarkToRename,
                finishedAtMillis = extra.finishedAtMillis.takeIf { state.isFinished },
                isChangingPlace = Work.PLACE_CHANGE in extra.running,
                isDeletingDownload = Work.DELETE in extra.running,
                offline = extra.offline,
            )

        private fun extrasOf(
            bookInfo: BookInfo,
            bookmarkState: BookmarkListState,
            playFromTarget: PlayFrom?,
            finishedAtMillis: Long?,
            failed: Boolean,
            detailed: Boolean,
            running: Set<Any>,
            offlineNow: Offline?,
        ) = Extras(
            info = bookInfo,
            bookmarks = bookmarkState.bookmarks,
            pendingPlayFrom = playFromTarget,
            finishedAtMillis = finishedAtMillis,
            bookmarkToRename = bookmarkState.toRename,
            loadFailed = failed,
            details =
                when {
                    detailed -> DetailsState.LOADED
                    failed -> DetailsState.UNAVAILABLE
                    else -> DetailsState.LOADING
                },
            running = running,
            offline = offlineNow,
        )

        /** The downloads' part of [openedState], as the reads that follow will make it. */
        private fun openedDownloadInputs(): DownloadInputs {
            val downloadList = downloads.value
            return DownloadInputs(
                tracks = tracks.value,
                downloads = downloadList,
                totalSeconds = totalSeconds.value,
                isFinished = isFinished.value,
                pendingDelete = pendingDelete.value,
                chapterStates = chapterDownloads.states(chapters.value, tracks.value, downloadList, totalSeconds.value),
            )
        }

        /** The state the page opens on, the first frame's, as the page's reads that follow will make it. */
        private fun openedState(): BookDetailsUiState =
            withExtras(
                pageState(
                    playbackConnection.playbackState.value,
                    book.value,
                    chapters.value,
                    SavedPlace(savedProgress.value, savedPlaceAt.value),
                    downloadInputs.value,
                ),
                extrasOf(
                    info.value,
                    BookmarkListState(bookmarks = bookmarks.value),
                    playFrom.target.value,
                    finishedAt.value,
                    loadFailed.value,
                    hasDetail.value,
                    actions.running.value,
                    offline.value,
                ),
            )

        init {
            viewModelScope.launch {
                serverReachability.backInReach.collect { recoverDetails(networkReturned = false) }
            }
            loadBook()
            viewModelScope.launch {
                observeAudiobook(libraryId, audiobookId).collect { summary ->
                    if (summary != null) showCatalogBook(summary)
                }
            }
            viewModelScope.launch {
                observeAudiobookDetail(libraryId, audiobookId).collect { detail ->
                    if (detail != null) showDetail(detail)
                }
            }
            viewModelScope.launch { observeBookProgress(audiobookId).collect(::showRecord) }
            viewModelScope.launch {
                availability.map { it.offline() }.distinctUntilChanged().collect { now ->
                    val wasOffline = offline.value != null
                    if (wasOffline && now == null) recoverDetails(networkReturned = true)
                    offline.value = now
                }
            }
        }

        fun playBook() {
            val book = book.value ?: return
            if (!uiState.value.canPlay) return
            // a second tap of a double tap on Pause lands on the Continue it turned into
            if (Work.PLAY_PAUSE in actions.running.value) return
            val inPlayer =
                playbackConnection.playbackState.value.audiobook
                    ?.id == book.id
            when {
                // Listen again, the player's own place included: a book finished on another device starts over
                uiState.value.isFinished && inPlayer -> {
                    playbackConnection.seekToBookSeconds(0.0, expectedAudiobookId = book.id)
                    playbackConnection.play()
                }

                uiState.value.isFinished -> {
                    playbackConnection.playAudiobook(book, startPositionSeconds = 0.0)
                }

                inPlayer -> {
                    playbackConnection.play()
                }

                else -> {
                    val progress = uiState.value.progressSeconds.takeIf { it > 0 }
                    playbackConnection.playAudiobook(book.copy(progressSeconds = progress))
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

        /** Marks the book finished, with Undo on the snackbar. Stops it first if the player has it. Not if it's finished. */
        fun markFinished() {
            val book = book.value ?: return
            val total = totalSeconds.value.takeIf { it > 0 } ?: return
            if (uiState.value.isFinished) return
            change(
                book.id,
                BookPlace(0.0, isFinished = true, finishedAtMillis = clock.nowMillis()),
                total,
                R.string.book_details_marked_finished,
            )
        }

        /** Reset progress, or Mark not finished for a finished book; with nothing to reset, nothing happens. */
        fun resetProgress() {
            val book = book.value ?: return
            val state = uiState.value
            if (!state.isFinished && !state.hasProgress) return
            val message =
                if (state.isFinished) {
                    R.string.book_details_marked_not_finished
                } else {
                    R.string.book_details_progress_reset
                }
            change(book.id, BookPlace(0.0, isFinished = false), totalSeconds.value.takeIf { it > 0 }, message)
        }

        /**
         * [placeEditor] saves in the app's scope, so leaving the page cancels neither the save nor its Undo. A change
         * tapped while one saves, or just after, is ignored: its Undo would go back to the first change, not before it.
         */
        private fun change(
            audiobookId: String,
            place: BookPlace,
            totalSeconds: Double?,
            @StringRes message: Int,
        ) {
            actions.track(Work.PLACE_CHANGE, InFlightActions.SETTLE_MILLIS) {
                startChange(audiobookId, place, totalSeconds, message)
            }
        }

        /** Shows [place] at once and saves it; the job is done once the save is, and its Undo offered. */
        private fun startChange(
            audiobookId: String,
            place: BookPlace,
            totalSeconds: Double?,
            @StringRes message: Int,
        ): Job {
            val previous = currentPlace()
            val editBefore = localEdit
            val edit = place.editedAt(clock.nowMillis(), totalSeconds)
            showPlace(place, edit)
            return placeEditor.move(libraryId, audiobookId, from = previous, place = place, totalSeconds) { moved ->
                if (moved.result == ProgressSaveResult.NOT_SAVED) {
                    showPlace(previous, editBefore)
                    ShownErrors.error("NOT_SAVED", "Book Details change")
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
                                        ShownErrors.error("NOT_SAVED", "Book Details undo")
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
            localEdit = edit
            edit?.let { savedPlaceAt.value = it.lastUpdateMillis }
            // the date first, so a book showing finished never shows it without its date
            finishedAt.value = place.finishedAtMillis
            savedProgress.value = place.positionSeconds
            isFinished.value = place.isFinished
        }

        private fun startAt(startSeconds: Double) {
            val book = book.value ?: return
            if (!uiState.value.canPlay) return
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

        /** Download and Cancel share one key: each turns into the other under the finger. */
        fun downloadBook() {
            val book = book.value ?: return
            if (!uiState.value.canDownload) return
            actions.launch(Work.BOOK_DOWNLOAD, InFlightActions.SETTLE_MILLIS) {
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
            actions.launch(Work.BOOK_DOWNLOAD, InFlightActions.SETTLE_MILLIS) {
                cancelBookDownload(book.id)
            }
        }

        /** A chapter's download button in the chapters sheet: a delete asks first. */
        fun onChapterDownload(action: ChapterDownloadAction) {
            val book = book.value ?: return
            val state = uiState.value
            if (action is ChapterDownloadAction.Download && !state.canDownload) return
            val detail = ChapterDownloadBook(state.chapters, tracks.value, state.totalSeconds, state.chapterDownloads)
            chapterDownloads
                .onAction(actions, libraryId, book.id, action, detail)
                ?.let { pendingDelete.value = it }
        }

        fun requestDeleteBook() {
            val book = book.value ?: return
            pendingDelete.value =
                DeleteDownloadTarget.Book(book.title, uiState.value.bookDownload.downloadedBytes)
        }

        /**
         * The dialog stays open, showing progress, until the delete is done. The delete runs in the app's scope, so
         * leaving the page doesn't cut it short.
         */
        fun confirmDelete() {
            val book = book.value ?: return
            val target = pendingDelete.value ?: return
            actions.track(Work.DELETE) {
                appScope.launch(mainDispatcher) {
                    when (target) {
                        is DeleteDownloadTarget.Chapter -> chapterDownloads.delete(libraryId, book.id, target.index)
                        is DeleteDownloadTarget.Book -> deleteBookDownload(book.id)
                    }
                    pendingDelete.value = null
                }
            }
        }

        fun dismissDelete() {
            pendingDelete.value = null
        }

        fun retry() = loadBook(asked = true)

        private fun recoverDetails(networkReturned: Boolean) {
            if (!detailsNeedRefresh() || availability.value.offline() != null) return
            if (loadJob?.isActive == true) {
                if (networkReturned) followedInFlightRecovery = false
                // The request's own headers can signal recovery before its body times out.
                if (!followedInFlightRecovery) recoveredDuringLoad = true
            } else if (networkReturned || !serverReachability.isUnreachable()) {
                loadBook(withProgressAndBookmarks = networkReturned)
            }
        }

        /** [asked]: the user's retry, which tries the server even while it's out of reach, once and briefly. */
        private fun loadBook(
            asked: Boolean = false,
            withProgressAndBookmarks: Boolean = true,
        ) {
            if (asked) {
                loadJob?.cancel()
            } else if (loadJob?.isActive == true) {
                return
            }
            catalogChangedDuringLoad = false
            recoveredDuringLoad = false
            followedInFlightRecovery = false
            loadJob =
                viewModelScope.launch(start = CoroutineStart.LAZY) {
                    var loaded = refreshDetails(asked, withProgressAndBookmarks)
                    // A successful read is already on the device, even if its observer hasn't run yet.
                    while (availability.value.offline() == null &&
                        (
                            (catalogChangedDuringLoad && catalogHasChanged()) ||
                                (recoveredDuringLoad && !loaded && detailsNeedRefresh())
                        )
                    ) {
                        followedInFlightRecovery = !(catalogChangedDuringLoad && catalogHasChanged())
                        catalogChangedDuringLoad = false
                        recoveredDuringLoad = false
                        loaded = refreshDetails(asked = false, withProgressAndBookmarks = false)
                    }
                }
            loadJob?.start()
        }

        private suspend fun refreshDetails(
            asked: Boolean,
            withProgressAndBookmarks: Boolean,
        ): Boolean {
            val offlineNow = availability.value.offline()
            if (offlineNow != null) {
                if (!hasDetail.value) {
                    ShownErrors.warning(offlineNow.name, BOOK_DETAILS)
                    loadFailed.value = true
                }
                return false
            }
            loadFailed.value = !asked && !hasDetail.value && serverReachability.isUnreachable()
            if (loadFailed.value) ShownErrors.error("SERVER_UNREACHABLE", BOOK_DETAILS)
            val session = getValidSessionUseCase()
            if (session == null) {
                if (!hasDetail.value) ShownErrors.error("NO_SESSION", BOOK_DETAILS)
                loadFailed.value = !hasDetail.value
                return false
            }
            if (withProgressAndBookmarks) {
                viewModelScope.launch { bookmarkInteractions.refresh() }
                viewModelScope.launch { fetchPlaybackProgress(session.baseUrl, session.accessToken, audiobookId) }
            }
            val refresh =
                suspend { refreshAudiobookDetail(session.baseUrl, session.accessToken, libraryId, audiobookId) }
            val refreshed = if (asked) AskedByUser.run(refresh) else refresh()
            if (refreshed is DomainResult.Failure) {
                if (detailsNeedRefresh()) ShownErrors.error(refreshed.error.name, BOOK_DETAILS)
                if (!hasDetail.value) {
                    loadFailed.value = true
                    if (asked) refreshed.error.retryMessage()?.let { snackbar.error(it) }
                }
                return false
            }
            return true
        }

        private fun showCatalogBook(summary: Audiobook) {
            val previous = catalogBook
            catalogBook = summary
            book.value = summary
            updateTotalSeconds()
            if (previous != null && summary.updatedAtMillis != previous.updatedAtMillis && catalogHasChanged() &&
                availability.value.offline() == null
            ) {
                if (loadJob?.isActive == true) {
                    catalogChangedDuringLoad = true
                } else {
                    loadBook(withProgressAndBookmarks = false)
                }
            }
        }

        private fun detailsNeedRefresh(): Boolean = !hasDetail.value || catalogHasChanged()

        private fun catalogHasChanged(): Boolean =
            catalogBook?.updatedAtMillis != null && detail?.isCurrentFor(catalogBook) != true

        /** Shows the book's [detail], from the device: its description, chapters, tracks and the rest. */
        private fun showDetail(detail: AudiobookDetail) {
            this.detail = detail
            hasDetail.value = true
            book.value = catalogBook ?: detail.audiobook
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
            detailDuration =
                scopeCalculator.totalDurationSeconds(
                    tracks = detail.tracks,
                    declaredDurationSeconds = detail.audiobook.durationInSeconds,
                )
            updateTotalSeconds()
        }

        private fun updateTotalSeconds() {
            val catalogDuration = catalogBook?.durationInSeconds?.takeIf { it > 0 }?.toDouble()
            totalSeconds.value = detailDuration ?: catalogDuration ?: recordDuration ?: 0.0
        }

        /** What a failed retry says; nothing where the local network's own prompt or the session's end says it. */
        private fun CatalogError.retryMessage(): Int? =
            when (this) {
                CatalogError.NETWORK -> R.string.error_server_unreachable
                CatalogError.CONNECTIVITY_UNAVAILABLE -> R.string.error_network
                CatalogError.LOCAL_NETWORK_ACCESS, CatalogError.AUTH -> null
                else -> R.string.error_unknown
            }

        private fun CatalogAvailability.offline(): Offline? =
            when {
                !isKnown || isOnline -> null
                isOfflineMode -> Offline.OFFLINE_MODE
                else -> Offline.NO_CONNECTION
            }

        /** Shows the device's [record] of the book, unless it's older than the page's own change, which it can't undo. */
        private fun showRecord(record: PlaybackProgress?) {
            val edit = localEdit
            if (edit != null && (record == null || ProgressMerge.isDeviceNewer(edit, record))) return
            savedPlaceAt.value = record?.lastUpdateMillis ?: 0L
            val resume = record?.resumeSeconds
            recordDuration = record?.durationSeconds?.takeIf { it > 0 }
            updateTotalSeconds()
            if (record != null && resume != null) {
                savedProgress.value = resume
                isFinished.value = false
                finishedAt.value = null
            } else {
                // the date first, so a book showing finished never shows it without its date
                finishedAt.value = record?.finishedAtMillis.takeIf { record?.isFinished == true }
                savedProgress.value = 0.0
                isFinished.value = record?.isFinished == true
            }
        }

        private enum class Work {
            PLACE_CHANGE,
            BOOK_DOWNLOAD,
            DELETE,
            PLAY_PAUSE,
        }

        private companion object {
            const val BOOK_DETAILS = "Book Details"
        }
    }
