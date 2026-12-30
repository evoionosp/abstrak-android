package org.evoionosp.abstrak.presentation.player
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import javax.inject.Named
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookChapter
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookTrack
import org.evoionosp.abstrak.domain.audiobook.playback.PlaybackPositionCalculator
import org.evoionosp.abstrak.domain.audiobook.usecase.ObserveAudiobookDetailUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.RefreshAudiobookDetailUseCase
import org.evoionosp.abstrak.domain.bookmark.model.Bookmark
import org.evoionosp.abstrak.domain.bookmark.usecase.AddBookmarkResult
import org.evoionosp.abstrak.domain.download.model.TrackDownload
import org.evoionosp.abstrak.domain.session.AccountDataLock
import org.evoionosp.abstrak.domain.session.usecase.GetValidSessionUseCase
import org.evoionosp.abstrak.domain.session.usecase.ObserveSessionUseCase
import org.evoionosp.abstrak.domain.settings.AppSettings
import org.evoionosp.abstrak.domain.settings.AppSettingsStore
import org.evoionosp.abstrak.playback.PlaybackConnection
import org.evoionosp.abstrak.playback.PlaybackNotice
import org.evoionosp.abstrak.playback.PlaybackState
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.snackbar.SnackbarType
import org.evoionosp.abstrak.presentation.ui.action.InFlightActions
import org.evoionosp.abstrak.presentation.ui.book.PlayFrom
import org.evoionosp.abstrak.presentation.ui.book.PlayFromConfirmation
import org.evoionosp.abstrak.presentation.ui.bookmark.BookmarkInteractions
import org.evoionosp.abstrak.presentation.ui.bookmark.BookmarkListController
import org.evoionosp.abstrak.presentation.ui.bookmark.BookmarkListState
import org.evoionosp.abstrak.presentation.ui.download.ChapterDownloadAction
import org.evoionosp.abstrak.presentation.ui.download.ChapterDownloadBook
import org.evoionosp.abstrak.presentation.ui.download.ChapterDownloads
import org.evoionosp.abstrak.presentation.ui.download.DeleteDownloadTarget
import org.evoionosp.abstrak.presentation.ui.download.DownloadUiState
import org.evoionosp.abstrak.presentation.ui.localnetwork.LocalNetworkPrompt
import org.evoionosp.abstrak.presentation.ui.message.ShownErrors
import org.evoionosp.abstrak.presentation.ui.message.SnackbarAction
import org.evoionosp.abstrak.presentation.ui.message.SnackbarController
import org.evoionosp.abstrak.presentation.ui.message.SnackbarMessage
import org.evoionosp.abstrak.presentation.ui.message.UiText
import org.evoionosp.abstrak.presentation.ui.nowplaying.NowPlayingReadiness
import timber.log.Timber

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class NowPlayingViewModel
    @Inject
    constructor(
        private val playbackConnection: PlaybackConnection,
        private val observeAudiobookDetail: ObserveAudiobookDetailUseCase,
        private val refreshAudiobookDetail: RefreshAudiobookDetailUseCase,
        private val getValidSessionUseCase: GetValidSessionUseCase,
        private val appSettingsStore: AppSettingsStore,
        private val snackbar: SnackbarController,
        private val bookmarks: BookmarkInteractions,
        private val chapterDownloads: ChapterDownloads,
        private val readiness: NowPlayingReadiness,
        private val localNetworkPrompt: LocalNetworkPrompt,
        @param:Named("application_scope") private val appScope: CoroutineScope,
        @param:Named("main") private val mainDispatcher: CoroutineDispatcher,
        private val observeSession: ObserveSessionUseCase,
        private val accountDataLock: AccountDataLock,
        private val positionCalculator: PlaybackPositionCalculator = PlaybackPositionCalculator(),
    ) : ViewModel() {
        val playbackState: StateFlow<PlaybackState> = playbackConnection.playbackState
        private val _playingAudiobook = MutableStateFlow<Audiobook?>(null)

        /**
         * The book the mini player and Now Playing show: the player's, once what they draw of it is read, or at once
         * when it takes over from one they show, so they never come in with defaults. Kept current from the start: the
         * first frame after the splash reads it before anything collected it.
         */
        val playingAudiobook: StateFlow<Audiobook?> = _playingAudiobook.asStateFlow()

        /** Read from the start, so the sleep timer sheet opens on the stored pick, never on the default first. */
        val sleepTimerMinutes: StateFlow<Int> =
            appSettingsStore.settings
                .map { it.sleepTimerMinutes }
                .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings.DEFAULT_SLEEP_TIMER_MINUTES)

        /** Null until the settings are read. */
        private val preferences: StateFlow<PlayerPreferences?> =
            appSettingsStore.settings
                .map { it.toPlayerPreferences() }
                .distinctUntilChanged()
                .stateIn(viewModelScope, SharingStarted.Eagerly, null)
        private val bookmarkList = BookmarkListController(bookmarks, viewModelScope, undoScope = appScope)

        /** Bookmark messages, shown in the bookmarks sheet while open: the app's snackbar sits behind it. */
        val bookmarkMessages: Flow<SnackbarMessage> = bookmarkList.messages
        private val playingBookId: Flow<String?> =
            playbackConnection.playbackState
                .map {
                    it.audiobook?.id
                }.distinctUntilChanged()
        private val playingBookmarks: Flow<PlayingBookmarks> =
            playingBookId.flatMapLatest { id ->
                bookmarkList
                    .withRenaming(if (id == null) flowOf(emptyList()) else bookmarks.observe(id))
                    .map { PlayingBookmarks(id, it) }
            }
        private val detail = MutableStateFlow(PlayingDetail())

        /** What the device has of the book [audiobookId]: [isRead] once it answered, with whatever it had. */
        private data class PlayingDetail(
            val audiobookId: String? = null,
            val chapters: List<AudiobookChapter> = emptyList(),
            val tracks: List<AudiobookTrack> = emptyList(),
            val totalSeconds: Double = 0.0,
            val isRead: Boolean = false,
        )

        /** The bookmarks of [audiobookId], once read. */
        private data class PlayingBookmarks(
            val audiobookId: String?,
            val state: BookmarkListState,
        )

        private data class PlayingDownloads(
            val audiobookId: String?,
            val downloads: List<TrackDownload>,
        )

        private data class ChapterDownloadStates(
            val audiobookId: String?,
            val states: List<DownloadUiState>,
        )

        private data class PendingChapterDelete(
            val libraryId: String,
            val audiobookId: String,
            val target: DeleteDownloadTarget.Chapter,
            val signInKey: String,
        )

        private val pendingChapterDelete = MutableStateFlow<PendingChapterDelete?>(null)
        private val playFrom = PlayFromConfirmation()
        private val actions = InFlightActions<Any>(viewModelScope)
        private val signInKey =
            observeSession()
                .map { it?.signInKey }
                .stateIn(viewModelScope, SharingStarted.Eagerly, null)
        private val playingDownloads: Flow<PlayingDownloads> =
            playingBookId.flatMapLatest { id ->
                if (id == null) {
                    flowOf(PlayingDownloads(null, emptyList()))
                } else {
                    chapterDownloads.observe(id).map { PlayingDownloads(id, it) }
                }
            }
        private var detailJob: Job? = null
        private var refreshJob: Job? = null

        // computed when the book's chapters, tracks or downloads change, not on every playback tick
        private val chapterDownloadStates: Flow<ChapterDownloadStates?> =
            combine(detail, playingDownloads) { book, downloads ->
                if (book.audiobookId != downloads.audiobookId) {
                    null
                } else {
                    ChapterDownloadStates(
                        book.audiobookId,
                        chapterDownloads.states(book.chapters, book.tracks, downloads.downloads, book.totalSeconds),
                    )
                }
            }.onStart { emit(null) }

        /** Kept current from the start, as [playingAudiobook]. */
        val uiState: StateFlow<NowPlayingUiState> =
            combine(
                playbackConnection.playbackState,
                detail,
                preferences,
                playingBookmarks,
            ) { playback, book, playerPreferences, playingMarks ->
                val id = playback.audiobook?.id
                val currentBook = book.takeIf { it.audiobookId == id }
                val currentMarks = playingMarks.state.takeIf { playingMarks.audiobookId == id }
                val isLoaded =
                    id != null && currentBook?.isRead == true && currentMarks != null && playerPreferences != null
                nowPlayingUiState(
                    playback,
                    currentBook?.totalSeconds ?: playback.audiobook?.durationInSeconds?.toDouble() ?: 0.0,
                    currentBook?.chapters.orEmpty(),
                    positionCalculator,
                    playerPreferences ?: PlayerPreferences(),
                ).copy(
                    bookmarks = currentMarks?.bookmarks.orEmpty(),
                    bookmarkToRename = currentMarks?.toRename?.takeIf { it.audiobookId == id },
                    isLoaded = isLoaded,
                )
            }.combine(
                combine(chapterDownloadStates, pendingChapterDelete, playFrom.target, actions.running, ::Extras),
            ) { state, extras ->
                val id = state.playback.audiobook?.id
                val delete = extras.chapterDelete?.takeIf { it.audiobookId == id }
                state.copy(
                    chapterDownloads =
                        extras.downloadStates
                            ?.takeIf { it.audiobookId == id }
                            ?.states
                            .orEmpty(),
                    pendingChapterDelete = delete?.target,
                    isDeletingChapter = delete != null && Work.DELETE_CHAPTER in extras.running,
                    pendingPlayFrom = extras.playFrom?.takeIf { it.audiobookId == id },
                )
            }.stateIn(viewModelScope, SharingStarted.Eagerly, NowPlayingUiState())

        private data class Extras(
            val downloadStates: ChapterDownloadStates?,
            val chapterDelete: PendingChapterDelete?,
            val playFrom: PlayFrom?,
            val running: Set<Any>,
        )

        init {
            viewModelScope.launch {
                uiState.collect { state ->
                    val book = state.playback.audiobook
                    _playingAudiobook.value = book?.takeIf { state.isLoaded || _playingAudiobook.value != null }
                    readiness.onStateLoaded(book?.id?.takeIf { state.isLoaded })
                }
            }
            viewModelScope.launch {
                playbackConnection.notices.collect { notice ->
                    if (notice.needsLocalNetworkAccess) {
                        localNetworkPrompt.show(if (notice is PlaybackNotice.Stopped) "Playback" else "Playback start")
                        return@collect
                    }
                    notice.recordShown()
                    val message = notice.toSnackbarMessage(::goToServerPlace)
                    if (notice.isNewsOfTheMoment) snackbar.showIfOnScreen(message) else snackbar.show(message)
                }
            }
            viewModelScope.launch {
                playbackConnection.playbackState
                    .map { it.audiobook }
                    .distinctUntilChangedBy { it?.id }
                    .collect { audiobook ->
                        if (audiobook != null) {
                            loadPlaying(audiobook)
                        } else {
                            detailJob?.cancel()
                            detail.value = PlayingDetail()
                            pendingChapterDelete.value = null
                            bookmarkList.requestRename(null)
                            playFrom.dismiss()
                        }
                    }
            }
            // the last book brought back asks nothing of the server until it plays
            viewModelScope.launch {
                playbackConnection.playbackState
                    .map { playback -> playback.audiobook?.takeUnless { playback.isRestored } }
                    .distinctUntilChangedBy { it?.id }
                    .collect { audiobook ->
                        refreshJob?.cancel()
                        if (audiobook != null) refreshPlaying(audiobook)
                    }
            }
        }

        fun togglePlayPause() {
            val playback = playbackState.value
            if (playback.isPlaying || playback.isBuffering) {
                playbackConnection.pause()
            } else {
                playbackConnection.play()
            }
        }

        fun stopPlayback() {
            playbackConnection.stopPlayback()
        }

        fun seekTo(positionMs: Long) {
            playbackConnection.seekTo(positionMs)
        }

        fun seekForward() {
            val seconds = preferences.value?.skipForwardSeconds ?: return
            playbackConnection.seekForward(seconds * MILLIS_PER_SECOND)
        }

        fun seekBackward() {
            val seconds = preferences.value?.skipBackwardSeconds ?: return
            playbackConnection.seekBackward(seconds * MILLIS_PER_SECOND)
        }

        fun setPlaybackSpeed(speed: Float) {
            playbackConnection.setPlaybackSpeed(speed)
        }

        fun armSleepTimer(minutes: Int) {
            playbackConnection.startSleepTimer(minutes)
        }

        fun saveSleepTimerMinutes(minutes: Int) {
            viewModelScope.launch {
                appSettingsStore.setSleepTimerMinutes(minutes)
            }
        }

        fun armSleepEndOfChapter() {
            val book = detail.value
            val target =
                sleepChapterTargetSeconds(
                    book.chapters,
                    playbackState.value.currentBookPositionSeconds,
                    book.totalSeconds,
                ) ?: return
            playbackConnection.startSleepAtChapterEnd(target)
        }

        fun cancelSleepTimer() {
            playbackConnection.cancelSleepTimer()
        }

        fun addBookmark() {
            val playback = playbackState.value
            val audiobook = playback.audiobook ?: return
            if (playback.isPreparing) {
                bookmarkList.show(SnackbarMessage(UiText.Resource(R.string.bookmark_book_loading)))
                return
            }
            val positionSeconds = playback.currentBookPositionSeconds
            // a second tap after the next second's position came in would add a second bookmark
            actions.launch(Work.ADD_BOOKMARK, InFlightActions.SETTLE_MILLIS) {
                val chapters = detail.value.chapters
                when (val result = bookmarks.add(audiobook.id, audiobook.title, chapters, positionSeconds)) {
                    is AddBookmarkResult.Added -> {
                        bookmarkList.show(
                            SnackbarMessage(
                                text = UiText.Resource(R.string.bookmark_added),
                                type = SnackbarType.SUCCESS,
                                action =
                                    SnackbarAction(UiText.Resource(R.string.bookmark_rename)) {
                                        requestRenameBookmark(result.bookmark)
                                    },
                            ),
                        )
                    }

                    is AddBookmarkResult.AlreadyBookmarked -> {
                        bookmarkList.show(SnackbarMessage(UiText.Resource(R.string.bookmark_already_here)))
                    }

                    is AddBookmarkResult.Failed -> {
                        Timber.w(result.cause, "Adding a bookmark to %s failed", audiobook.id)
                        ShownErrors.error("NOT_SAVED", "Add bookmark")
                        bookmarkList.show(
                            SnackbarMessage(UiText.Resource(R.string.bookmark_not_saved), SnackbarType.ERROR),
                        )
                    }
                }
            }
        }

        /** Asks first when that would leave the listener's place; play or pause stays as it was. */
        fun openBookmark(bookmark: Bookmark) {
            val playback = playbackState.value
            if (playback.audiobook?.id != bookmark.audiobookId) return
            playFrom.request(PlayFrom.AtBookmark(bookmark), playback.currentBookPositionSeconds, ::goTo)
        }

        fun requestRenameBookmark(bookmark: Bookmark?) {
            if (bookmark == null || bookmark.audiobookId == playbackState.value.audiobook?.id) {
                bookmarkList.requestRename(bookmark)
            }
        }

        fun renameBookmark(
            bookmark: Bookmark,
            title: String,
        ) {
            if (bookmark.audiobookId == playbackState.value.audiobook?.id) bookmarkList.rename(bookmark, title)
        }

        /** Deletes a bookmark, with Undo on the snackbar. */
        fun deleteBookmark(bookmark: Bookmark) {
            if (bookmark.audiobookId == playbackState.value.audiobook?.id) bookmarkList.delete(bookmark)
        }

        /** Sends bookmark changes and reads ones made on other devices; offline, it waits for the background sync. */
        fun refreshBookmarks() = bookmarkList.refresh()

        /** A chapter's download button in the chapters sheet showing [audiobookId]: a delete asks first. */
        fun onChapterDownload(
            audiobookId: String,
            action: ChapterDownloadAction,
        ) {
            val audiobook = playbackState.value.audiobook?.takeIf { it.id == audiobookId } ?: return
            val state = uiState.value.takeIf { it.playback.audiobook?.id == audiobookId } ?: return
            val detail = detail.value.takeIf { it.audiobookId == audiobookId } ?: return
            val book = ChapterDownloadBook(state.chapters, detail.tracks, state.totalSeconds, state.chapterDownloads)
            val target = chapterDownloads.onAction(actions, audiobook.libraryId, audiobook.id, action, book) ?: return
            val owner = signInKey.value ?: return
            pendingChapterDelete.value = PendingChapterDelete(audiobook.libraryId, audiobook.id, target, owner)
        }

        /** Deletes the chapter download asked about, of the book it was asked for, whatever plays now. */
        fun confirmChapterDelete() {
            val pending = pendingChapterDelete.value ?: return
            actions.track(Work.DELETE_CHAPTER) {
                appScope.launch(mainDispatcher) {
                    try {
                        accountDataLock.withLock {
                            if (observeSession().first()?.signInKey != pending.signInKey) return@withLock
                            chapterDownloads.delete(pending.libraryId, pending.audiobookId, pending.target.index)
                        }
                    } finally {
                        if (pendingChapterDelete.value === pending) pendingChapterDelete.value = null
                    }
                }
            }
        }

        fun dismissChapterDelete() {
            pendingChapterDelete.value = null
        }

        fun nextChapter() {
            playbackConnection.skipToNextChapter()
        }

        fun previousChapter() {
            playbackConnection.skipToPreviousChapter()
        }

        /** Goes to [chapter]'s start, asking first when that would leave the listener's place. */
        fun playChapter(
            audiobookId: String,
            chapter: AudiobookChapter,
        ) {
            val playback = playbackState.value
            if (playback.audiobook?.id != audiobookId) return
            playFrom.request(PlayFrom.Chapter(audiobookId, chapter), playback.currentBookPositionSeconds, ::goTo)
        }

        fun confirmPlayFrom() = playFrom.confirm(::goTo)

        fun dismissPlayFrom() = playFrom.dismiss()

        /** Takes the book back to where it was listened to on another device, if it's still the book playing. */
        private fun goToServerPlace(
            audiobookId: String,
            seconds: Double,
        ) {
            if (playbackState.value.audiobook?.id != audiobookId) return
            playbackConnection.seekToBookSeconds(seconds, expectedAudiobookId = audiobookId)
        }

        private fun goTo(target: PlayFrom) {
            // a different book may have loaded, or be loading, while the question was open
            if (playbackState.value.audiobook?.id != target.audiobookId) return
            playbackConnection.seekToBookSeconds(target.seconds, expectedAudiobookId = target.audiobookId)
        }

        private fun loadPlaying(audiobook: Audiobook) {
            detailJob?.cancel()
            // questions asked about the last book don't carry over to this one
            pendingChapterDelete.value = null
            bookmarkList.requestRename(null)
            playFrom.dismiss()
            detail.value = PlayingDetail(audiobook.id, totalSeconds = audiobook.durationInSeconds?.toDouble() ?: 0.0)
            // the cached detail, so chapters and downloads show without waiting on the network
            detailJob =
                viewModelScope.launch {
                    observeAudiobookDetail(audiobook.libraryId, audiobook.id)
                        .collect { cached ->
                            detail.update { book ->
                                if (book.audiobookId != audiobook.id) return@update book
                                if (cached == null) return@update book.copy(isRead = true)
                                val total =
                                    cached.audiobook.durationInSeconds?.toDouble()
                                        ?: cached.tracks
                                            .lastOrNull()
                                            ?.let {
                                                (it.startOffsetInSeconds + it.durationInSeconds)
                                                    .toDouble()
                                            }
                                book.copy(
                                    chapters = cached.chapters,
                                    tracks = cached.tracks,
                                    totalSeconds = total?.takeIf { it > 0 } ?: book.totalSeconds,
                                    isRead = true,
                                )
                            }
                        }
                }
        }

        /** What the server has of the book in the player: its bookmarks and its detail. */
        private fun refreshPlaying(audiobook: Audiobook) {
            refreshBookmarks()
            refreshJob =
                viewModelScope.launch {
                    val session = getValidSessionUseCase() ?: return@launch
                    refreshAudiobookDetail(
                        baseUrl = session.baseUrl,
                        accessToken = session.accessToken,
                        libraryId = audiobook.libraryId,
                        audiobookId = audiobook.id,
                    )
                }
        }

        private enum class Work {
            ADD_BOOKMARK,
            DELETE_CHAPTER,
        }
    }

private const val MILLIS_PER_SECOND = 1_000L
