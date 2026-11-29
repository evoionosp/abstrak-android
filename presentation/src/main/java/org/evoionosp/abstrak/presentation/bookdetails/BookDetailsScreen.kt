package org.evoionosp.abstrak.presentation.bookdetails
import android.content.res.Configuration
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material3.Button
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicatorDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookChapter
import org.evoionosp.abstrak.domain.bookmark.model.Bookmark
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.bookdetails.components.BookDetailsTopBar
import org.evoionosp.abstrak.presentation.designsystem.theme.LocalAbstrakExtendedColors
import org.evoionosp.abstrak.presentation.designsystem.theme.abstrakExtendedColors
import org.evoionosp.abstrak.presentation.designsystem.theme.colorMode
import org.evoionosp.abstrak.presentation.ui.cover.CoverScheme
import org.evoionosp.abstrak.presentation.ui.cover.animateCoverColorScheme
import org.evoionosp.abstrak.presentation.ui.cover.rememberCoverScheme
import org.evoionosp.abstrak.presentation.ui.download.ChapterDownloadAction
import org.evoionosp.abstrak.presentation.ui.image.CoverArt

sealed interface BookDetailsAction {
    /** Loads the book again after it failed. */
    data object Retry : BookDetailsAction

    data object Play : BookDetailsAction

    data class PlayChapter(
        val chapter: AudiobookChapter,
    ) : BookDetailsAction

    data object DownloadBook : BookDetailsAction

    data object CancelBookDownload : BookDetailsAction

    data object DeleteBookDownload : BookDetailsAction

    /** A chapter's download button in the chapters sheet. */
    data class ChapterDownload(
        val action: ChapterDownloadAction,
    ) : BookDetailsAction

    /** Opens a sheet over the page, or closes it with [BookSheet.NONE]. */
    data class OpenSheet(
        val sheet: BookSheet,
    ) : BookDetailsAction

    data object MarkFinished : BookDetailsAction

    /** Reset progress, or Mark not finished for a finished book: both put it back at its start. */
    data object ResetProgress : BookDetailsAction

    data class PlayBookmark(
        val bookmark: Bookmark,
    ) : BookDetailsAction

    /** Opens the rename dialog for [bookmark]. */
    data class RenameBookmark(
        val bookmark: Bookmark,
    ) : BookDetailsAction

    data class DeleteBookmark(
        val bookmark: Bookmark,
    ) : BookDetailsAction
}

/**
 * A book's page, in colors taken from its cover when [themeFromCover] (the Book cover theme
 * setting), else in the app's. Until the page can show as it will look (the book, its cover's
 * colors when it uses them, and its cover and backdrop images loaded), the back button and a big
 * loading indicator in the app's colors; then the page fades in, complete.
 */
@Composable
internal fun BookDetailsScreen(
    state: BookDetailsUiState,
    onBackClick: () -> Unit,
    onAction: (BookDetailsAction) -> Unit,
    modifier: Modifier = Modifier,
    miniTrailPadding: Dp = 0.dp,
    themeFromCover: Boolean = true,
    openSheet: BookSheet = BookSheet.NONE,
    bookmarkSnackbar: SnackbarHostState = remember { SnackbarHostState() },
    overlays: @Composable () -> Unit = {},
) {
    val audiobook = state.audiobook
    val isLandscape =
        LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val coverScheme =
        when {
            audiobook == null -> {
                CoverScheme.Pending
            }

            // the app's own colors: nothing to wait for
            !themeFromCover -> {
                CoverScheme.Ready(scheme = null)
            }

            else -> {
                val cover =
                    remember(audiobook.coverUrl, audiobook.title, audiobook.author) {
                        CoverArt(audiobook.coverUrl, audiobook.title, audiobook.author)
                    }
                rememberCoverScheme(cover)
            }
        }
    val ready =
        audiobook != null &&
            rememberPageReady(
                key = audiobook.id,
                colorsSettled = coverScheme is CoverScheme.Ready,
                loadImages = rememberBookImagesLoader(audiobook, BookDetailsDefaults.coverSize()),
            )
    Crossfade(
        targetState = ready,
        modifier = modifier.fillMaxSize(),
        animationSpec = tween(BookDetailsDefaults.REVEAL_MILLIS),
        label = "BookDetailsReveal",
    ) { showPage ->
        if (showPage && audiobook != null) {
            BookDetailsThemedPage(
                audiobook = audiobook,
                state = state,
                coverScheme = coverScheme,
                isLandscape = isLandscape,
                onBackClick = onBackClick,
                onAction = onAction,
                miniTrailPadding = miniTrailPadding,
            ) {
                // in the page's colors, like the page: its sheets, and the dialogs over them
                BookDetailsSheets(
                    openSheet = openSheet,
                    state = state,
                    bookmarkSnackbar = bookmarkSnackbar,
                    onAction = onAction,
                )
                overlays()
            }
        } else if (state.loadFailed) {
            BookDetailsLoadFailed(onRetry = { onAction(BookDetailsAction.Retry) }, onBackClick = onBackClick)
        } else {
            BookDetailsLoading(onBackClick = onBackClick)
        }
    }
}

/** The book isn't on the device and the server couldn't send it: what happened, and Retry. */
@Composable
private fun BookDetailsLoadFailed(
    onRetry: () -> Unit,
    onBackClick: () -> Unit,
) {
    Surface(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                imageVector = Icons.Rounded.CloudOff,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(48.dp),
            )
            Text(
                text = stringResource(R.string.book_details_load_failed),
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
            )
            Text(
                text = stringResource(R.string.book_details_load_failed_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Button(onClick = onRetry) { Text(stringResource(R.string.retry)) }
        }
        BookDetailsTopBar(title = "", collapsed = false, onBackClick = onBackClick)
    }
}

@Composable
private fun BookDetailsLoading(onBackClick: () -> Unit) {
    Surface(modifier = Modifier.fillMaxSize()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            BookDetailsLoadingIndicator()
        }
        BookDetailsTopBar(title = "", collapsed = false, onBackClick = onBackClick)
    }
}

@Composable
private fun BookDetailsThemedPage(
    audiobook: Audiobook,
    state: BookDetailsUiState,
    coverScheme: CoverScheme,
    isLandscape: Boolean,
    onBackClick: () -> Unit,
    onAction: (BookDetailsAction) -> Unit,
    miniTrailPadding: Dp,
    overlays: @Composable () -> Unit,
) {
    val colorScheme = animateCoverColorScheme(coverScheme)
    val isDark = MaterialTheme.colorMode.isDark
    // success and warning harmonized with the cover's colors, like the rest of the page
    val extendedColors =
        remember(colorScheme.primary, isDark) { abstrakExtendedColors(colorScheme.primary, isLight = !isDark) }
    MaterialTheme(colorScheme = colorScheme) {
        CompositionLocalProvider(LocalAbstrakExtendedColors provides extendedColors) {
            Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
                if (isLandscape) {
                    BookDetailsLandscape(
                        audiobook = audiobook,
                        state = state,
                        onAction = onAction,
                        onBackClick = onBackClick,
                        miniTrailPadding = miniTrailPadding,
                    )
                } else {
                    BookDetailsPortrait(
                        audiobook = audiobook,
                        state = state,
                        onAction = onAction,
                        onBackClick = onBackClick,
                        miniTrailPadding = miniTrailPadding,
                    )
                }
            }
            overlays()
        }
    }
}

/** The pull to refresh indicator's Expressive loading shape, in its colors, at four times its size. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun BookDetailsLoadingIndicator(modifier: Modifier = Modifier) {
    val loading = stringResource(R.string.loading)
    ContainedLoadingIndicator(
        modifier = modifier.size(BookDetailsDefaults.LoadingIndicatorSize).semantics { contentDescription = loading },
        containerColor = PullToRefreshDefaults.loadingIndicatorContainerColor,
        indicatorColor = PullToRefreshDefaults.loadingIndicatorColor,
    )
}

internal object BookDetailsDefaults {
    /** Four times the pull to refresh indicator, 192dp, for a whole page that is loading. */
    val LoadingIndicatorSize = LoadingIndicatorDefaults.ContainerWidth * 4

    /** How long the ready page takes to fade in over the loading indicator. */
    const val REVEAL_MILLIS = 300

    private const val COVER_WIDTH_FRACTION = 0.68f
    private const val COVER_HEIGHT_FRACTION = 0.42f
    private val CoverMaxSize = 320.dp

    /**
     * The header's cover: most of a phone's width, held down by the window's height in landscape
     * and capped on big screens.
     */
    fun coverSize(
        windowWidth: Dp,
        windowHeight: Dp,
    ): Dp = minOf(windowWidth * COVER_WIDTH_FRACTION, windowHeight * COVER_HEIGHT_FRACTION, CoverMaxSize)

    @Composable
    fun coverSize(): Dp {
        val window = LocalWindowInfo.current.containerSize
        return with(LocalDensity.current) { coverSize(window.width.toDp(), window.height.toDp()) }
    }
}
