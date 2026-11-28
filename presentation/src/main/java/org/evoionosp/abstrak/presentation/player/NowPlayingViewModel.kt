package org.evoionosp.abstrak.presentation.player
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import javax.inject.Named
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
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
import org.evoionosp.abstrak.domain.session.usecase.GetValidSessionUseCase
import org.evoionosp.abstrak.domain.settings.AppSettings
import org.evoionosp.abstrak.domain.settings.AppSettingsStore
import org.evoionosp.abstrak.playback.PlaybackConnection
import org.evoionosp.abstrak.playback.PlaybackState
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.snackbar.SnackbarType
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
import org.evoionosp.abstrak.presentation.ui.message.SnackbarAction
import org.evoionosp.abstrak.presentation.ui.message.SnackbarController
import org.evoionosp.abstrak.presentation.ui.message.SnackbarMessage
import org.evoionosp.abstrak.presentation.ui.message.UiText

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
        @param:Named("application_scope") private val appScope: CoroutineScope,
        private val positionCalculator: PlaybackPositionCalculator = PlaybackPositionCalculator(),
    ) : ViewModel() {
        val playbackState: StateFlow<PlaybackState> = playbackConnection.playbackState
        val playingAudiobook: StateFlow<Audiobook?> =
            playbackConnection.playbackState
                .map { it.audiobook }
                .stateIn(
                    viewModelScope,
                    SharingStarted.WhileSubscribed(5_000),
                    playbackConnection.playbackState.value.audiobook,
                )
        val sleepTimerMinutes: StateFlow<Int> =
            appSettingsStore.settings
                .map { it.sleepTimerMinutes }
                .stateIn(
                    viewModelScope,
                    SharingStarted.WhileSubscribed(5_000),
                    AppSettings.DEFAULT_SLEEP_TIMER_MINUTES,
                )
        private val preferences: StateFlow<PlayerPreferences> =
            appSettingsStore.settings
                .map { it.toPlayerPreferences() }
                .distinctUntilChanged()
                .stateIn(viewModelScope, SharingStarted.Eagerly, PlayerPreferences())
        private val bookmarkList = BookmarkListController(bookmarks, viewModelScope, undoScope = appScope)

        /**
         * What adding or deleting a bookmark says ("Bookmark added · Rename", "Bookmark deleted · Undo"),
         * shown in the bookmarks sheet while it's open, since the app's snackbar sits behind it.
         */
        val bookmarkMessages: Flow<SnackbarMessage> = bookmarkList.messages
        private val playingBookId: Flow<String?> =
            playbackConnection.playbackState
                .map {
                    it.audiobook?.id
                }.distinctUntilChanged()
        private val playingBookmarks: Flow<BookmarkListState> =
            bookmarkList.withRenaming(
                playingBookId.flatMapLatest { id -> if (id == null) flowOf(emptyList()) else bookmarks.observe(id) },
            )
        private val totalSeconds = MutableStateFlow(0.0)
        private val chapters = MutableStateFlow<List<AudiobookChapter>>(emptyList())
        private val tracks = MutableStateFlow<List<AudiobookTrack>>(emptyList())

        /** A chapter download to delete once confirmed, with the book it was asked for. */
        private data class PendingChapterDelete(
            val libraryId: String,
            val audiobookId: String,
            val target: DeleteDownloadTarget.Chapter,
        )

        private val pendingChapterDelete = MutableStateFlow<PendingChapterDelete?>(null)
        private val playFrom = PlayFromConfirmation()
        private val playingDownloads: Flow<List<TrackDownload>> =
            playingBookId.flatMapLatest { id -> if (id == null) flowOf(emptyList()) else chapterDownloads.observe(id) }
        private var detailJob: Job? = null

        // computed when the book's chapters, tracks or downloads change, not on every playback tick
        private val chapterDownloadStates: Flow<List<DownloadUiState>> =
            combine(chapters, tracks, playingDownloads, totalSeconds) { chapterList, trackList, downloads, total ->
                chapterDownloads.states(chapterList, trackList, downloads, total)
            }
        val uiState: StateFlow<NowPlayingUiState> =
            combine(
                playbackConnection.playbackState,
                totalSeconds,
                chapters,
                preferences,
                playingBookmarks,
            ) { playback, total, chapterList, playerPreferences, bookmarkState ->
                nowPlayingUiState(playback, total, chapterList, positionCalculator, playerPreferences)
                    .copy(bookmarks = bookmarkState.bookmarks, bookmarkToRename = bookmarkState.toRename)
            }.combine(
                combine(chapterDownloadStates, pendingChapterDelete, playFrom.target, ::Triple),
            ) { state, (downloadStates, deleting, playFromTarget) ->
                state.copy(
                    chapterDownloads = downloadStates,
                    pendingChapterDelete = deleting?.target,
                    pendingPlayFrom = playFromTarget,
                )
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NowPlayingUiState())

        init {
            viewModelScope.launch {
                playbackConnection.notices.collect { snackbar.show(it.toSnackbarMessage()) }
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
                            chapters.value = emptyList()
                            tracks.value = emptyList()
                            totalSeconds.value = 0.0
                            pendingChapterDelete.value = null
                        }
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

        /** Skips ahead by the listener's chosen skip forward length. */
        fun seekForward() {
            playbackConnection.seekForward(preferences.value.skipForwardSeconds * MILLIS_PER_SECOND)
        }

        /** Skips back by the listener's chosen skip backward length. */
        fun seekBackward() {
            playbackConnection.seekBackward(preferences.value.skipBackwardSeconds * MILLIS_PER_SECOND)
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
            val target =
                sleepChapterTargetSeconds(
                    chapters.value,
                    playbackState.value.currentBookPositionSeconds,
                    totalSeconds.value,
                ) ?: return
            playbackConnection.startSleepAtChapterEnd(target)
        }

        fun cancelSleepTimer() {
            playbackConnection.cancelSleepTimer()
        }

        /**
         * Bookmarks where playback is now, offering to rename it right away. While the book loads
         * there's no place in it yet (the player still holds the last one), so it says so instead,
         * as the notification's button does.
         */
        fun addBookmark() {
            val playback = playbackState.value
            val audiobook = playback.audiobook ?: return
            if (playback.isPreparing) {
                bookmarkList.show(SnackbarMessage(UiText.Resource(R.string.bookmark_book_loading)))
                return
            }
            val positionSeconds = playback.currentBookPositionSeconds
            viewModelScope.launch {
                when (val result = bookmarks.add(audiobook.id, audiobook.title, chapters.value, positionSeconds)) {
                    is AddBookmarkResult.Added -> {
                        bookmarkList.show(
                            SnackbarMessage(
                                text = UiText.Resource(R.string.bookmark_added),
                                type = SnackbarType.SUCCESS,
                                action =
                                    SnackbarAction(UiText.Resource(R.string.bookmark_rename)) {
                                        bookmarkList.requestRename(result.bookmark)
                                    },
                            ),
                        )
                    }

                    is AddBookmarkResult.AlreadyBookmarked -> {
                        bookmarkList.show(SnackbarMessage(UiText.Resource(R.string.bookmark_already_here)))
                    }

                    is AddBookmarkResult.Failed -> {
                        bookmarkList.show(
                            SnackbarMessage(UiText.Resource(R.string.bookmark_not_saved), SnackbarType.ERROR),
                        )
                    }
                }
            }
        }

        /**
         * Goes to a bookmark of the playing book, asking first when that would leave the listener's
         * place; play or pause stays as it was.
         */
        fun openBookmark(bookmark: Bookmark) {
            val playback = playbackState.value
            if (playback.audiobook?.id != bookmark.audiobookId) return
            playFrom.request(PlayFrom.AtBookmark(bookmark), playback.currentBookPositionSeconds, ::goTo)
        }

        fun requestRenameBookmark(bookmark: Bookmark?) = bookmarkList.requestRename(bookmark)

        fun renameBookmark(
            bookmark: Bookmark,
            title: String,
        ) = bookmarkList.rename(bookmark, title)

        /** Deletes a bookmark, with Undo on the snackbar. */
        fun deleteBookmark(bookmark: Bookmark) = bookmarkList.delete(bookmark)

        /** Sends bookmark changes and reads ones made on other devices; offline, it waits for the background sync. */
        fun refreshBookmarks() = bookmarkList.refresh()

        /** A chapter's download button in the chapters sheet showing [audiobookId]: a delete asks first. */
        fun onChapterDownload(
            audiobookId: String,
            action: ChapterDownloadAction,
        ) {
            val audiobook = playbackState.value.audiobook?.takeIf { it.id == audiobookId } ?: return
            val state = uiState.value
            val book = ChapterDownloadBook(state.chapters, tracks.value, state.totalSeconds, state.chapterDownloads)
            chapterDownloads
                .onAction(viewModelScope, audiobook.libraryId, audiobook.id, action, book)
                ?.let { pendingChapterDelete.value = PendingChapterDelete(audiobook.libraryId, audiobook.id, it) }
        }

        /** Deletes the chapter download asked about, of the book it was asked for, whatever plays now. */
        fun confirmChapterDelete() {
            val pending = pendingChapterDelete.value ?: return
            viewModelScope.launch {
                chapterDownloads.delete(pending.libraryId, pending.audiobookId, pending.target.index)
                pendingChapterDelete.value = null
            }
        }

        fun dismissChapterDelete() {
            pendingChapterDelete.value = null
        }

        fun nextChapter() {
            playbackConnection.skipToNextChapter(chapters.value)
        }

        fun previousChapter() {
            playbackConnection.skipToPreviousChapter(chapters.value)
        }

        /**
         * Goes to the start of a chapter of [audiobookId] picked in the chapters sheet, asking first
         * when that would leave the listener's place.
         */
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

        private fun goTo(target: PlayFrom) {
            // a different book may have loaded, or be loading, while the question was open: the
            // player checks the book it holds, not just the one shown
            if (playbackState.value.audiobook?.id != target.audiobookId) return
            playbackConnection.seekToBookSeconds(target.seconds, expectedAudiobookId = target.audiobookId)
        }

        private fun loadPlaying(audiobook: Audiobook) {
            refreshBookmarks()
            detailJob?.cancel()
            chapters.value = emptyList()
            tracks.value = emptyList()
            // questions asked about the last book don't carry over to this one
            pendingChapterDelete.value = null
            playFrom.dismiss()
            totalSeconds.value = audiobook.durationInSeconds?.toDouble() ?: 0.0
            detailJob =
                viewModelScope.launch {
                    // the cached detail first, so chapters and downloads show without waiting on the network
                    launch {
                        observeAudiobookDetail(audiobook.libraryId, audiobook.id)
                            .collect { detail ->
                                if (detail != null) {
                                    chapters.value = detail.chapters
                                    tracks.value = detail.tracks
                                    val total =
                                        detail.audiobook.durationInSeconds?.toDouble()
                                            ?: detail.tracks
                                                .lastOrNull()
                                                ?.let {
                                                    (it.startOffsetInSeconds + it.durationInSeconds)
                                                        .toDouble()
                                                }
                                    if (total != null && total > 0) {
                                        totalSeconds.update { total }
                                    }
                                }
                            }
                    }
                    val session = getValidSessionUseCase()
                    if (session != null) {
                        refreshAudiobookDetail(
                            baseUrl = session.baseUrl,
                            accessToken = session.accessToken,
                            libraryId = audiobook.libraryId,
                            audiobookId = audiobook.id,
                        )
                    }
                }
        }
    }

private const val MILLIS_PER_SECOND = 1_000L
