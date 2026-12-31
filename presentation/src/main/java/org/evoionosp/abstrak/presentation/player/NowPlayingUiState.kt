package org.evoionosp.abstrak.presentation.player
import androidx.compose.runtime.Composable
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookChapter
import org.evoionosp.abstrak.domain.audiobook.playback.PlaybackPositionCalculator
import org.evoionosp.abstrak.domain.bookmark.model.Bookmark
import org.evoionosp.abstrak.domain.settings.AppSettings
import org.evoionosp.abstrak.playback.PlaybackState
import org.evoionosp.abstrak.playback.SleepTimerState
import org.evoionosp.abstrak.presentation.ui.book.PlayFrom
import org.evoionosp.abstrak.presentation.ui.download.DeleteDownloadTarget
import org.evoionosp.abstrak.presentation.ui.download.DownloadUiState
import org.evoionosp.abstrak.presentation.ui.names.shownNames

data class NowPlayingUiState(
    val playback: PlaybackState = PlaybackState(),
    val totalSeconds: Double = 0.0,
    val chapters: List<AudiobookChapter> = emptyList(),
    val currentChapterIndex: Int = -1,
    val bookProgress: Float = 0f,
    val sleepFooter: SleepFooter = SleepFooter.Off,
    val endOfChapterAvailable: Boolean = false,
    val chapterTimeLeftMs: Long? = null,
    val isLoading: Boolean = false,
    val preferences: PlayerPreferences = PlayerPreferences(),
    /** The playing book's bookmarks, in order through the book. */
    val bookmarks: List<Bookmark> = emptyList(),
    val bookmarkToRename: Bookmark? = null,
    /** Each chapter's download button, by index. */
    val chapterDownloads: List<DownloadUiState> = emptyList(),
    val pendingChapterDelete: DeleteDownloadTarget.Chapter? = null,
    /** The chapter download delete asked about is under way: its dialog shows progress until it's done. */
    val isDeletingChapter: Boolean = false,
    /** A chapter or bookmark to go to once the listener confirms leaving their place. */
    val pendingPlayFrom: PlayFrom? = null,
    /** What the device has of the book in the player is read: its chapters, its bookmarks and the settings drawn here. */
    val isLoaded: Boolean = false,
) {
    val currentChapter: AudiobookChapter? get() = chapters.getOrNull(currentChapterIndex)
}

/** What the chapter the book is in is called; null when it's in none. */
@Composable
internal fun NowPlayingUiState.chapterTitle(): String? =
    currentChapter?.let { shownNames().chapter(it.title, currentChapterIndex) }

data class PlayerPreferences(
    val showBookProgress: Boolean = false,
    val wavySeekBar: Boolean = true,
    val skipBackwardSeconds: Int = AppSettings.DEFAULT_SKIP_BACKWARD_SECONDS,
    val skipForwardSeconds: Int = AppSettings.DEFAULT_SKIP_FORWARD_SECONDS,
)

internal fun AppSettings.toPlayerPreferences(): PlayerPreferences =
    PlayerPreferences(
        showBookProgress = showNowPlayingBookProgress,
        wavySeekBar = useWavySeekBar,
        skipBackwardSeconds = skipBackwardSeconds,
        skipForwardSeconds = skipForwardSeconds,
    )

sealed interface SleepFooter {
    data object Off : SleepFooter

    data class Minutes(
        val minutes: Int,
    ) : SleepFooter

    data object EndOfChapter : SleepFooter
}

internal fun nowPlayingUiState(
    playback: PlaybackState,
    totalSeconds: Double,
    chapters: List<AudiobookChapter>,
    positionCalculator: PlaybackPositionCalculator,
    preferences: PlayerPreferences = PlayerPreferences(),
): NowPlayingUiState {
    val positionSeconds = playback.currentBookPositionSeconds
    val chapterIndex = positionCalculator.chapterIndexAt(positionSeconds, chapters)
    val chapterEndSeconds = sleepChapterTargetSeconds(chapters, positionSeconds, totalSeconds)
    val speed = playback.playbackSpeed.takeIf { it > 0f } ?: 1f
    return NowPlayingUiState(
        playback = playback,
        totalSeconds = totalSeconds,
        chapters = chapters,
        currentChapterIndex = chapterIndex,
        bookProgress =
            if (totalSeconds > 0) (positionSeconds / totalSeconds).toFloat().coerceIn(0f, 1f) else 0f,
        sleepFooter = sleepFooter(playback.sleepTimer, playback.sleepRemainingMs),
        endOfChapterAvailable = chapterEndSeconds != null,
        chapterTimeLeftMs = chapterEndSeconds?.let { ((it - positionSeconds) * 1000 / speed).toLong() },
        isLoading = playback.isPreparing || playback.isBuffering,
        preferences = preferences,
    )
}

internal fun sleepFooter(
    sleepTimer: SleepTimerState,
    remainingMs: Long?,
): SleepFooter =
    when (sleepTimer) {
        SleepTimerState.Off -> {
            SleepFooter.Off
        }

        is SleepTimerState.Timer -> {
            SleepFooter.Minutes((((remainingMs ?: 0L) + 59_999) / 60_000).coerceAtLeast(1).toInt())
        }

        is SleepTimerState.EndOfChapter -> {
            SleepFooter.EndOfChapter
        }
    }

internal fun sleepChapterTargetSeconds(
    chapters: List<AudiobookChapter>,
    positionSeconds: Double,
    totalSeconds: Double,
): Double? {
    val index = chapters.indexOfLast { it.startInSeconds <= positionSeconds }
    chapters
        .getOrNull(index)
        ?.endInSeconds
        ?.toDouble()
        ?.takeIf { it > positionSeconds }
        ?.let { return it }
    chapters
        .getOrNull(index + 1)
        ?.startInSeconds
        ?.toDouble()
        ?.takeIf { it > positionSeconds }
        ?.let { return it }
    return totalSeconds.takeIf { it > positionSeconds }
}
