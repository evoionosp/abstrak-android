package org.evoionosp.abstrak.presentation.bookdetails
import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicatorDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import org.evoionosp.abstrak.presentation.ui.cover.rememberCoverColorScheme
import org.evoionosp.abstrak.presentation.ui.image.CoverArt

sealed interface BookDetailsAction {
    data object Play : BookDetailsAction

    data class PlayChapter(
        val chapter: AudiobookChapter,
    ) : BookDetailsAction

    data object DownloadBook : BookDetailsAction

    data object CancelBookDownload : BookDetailsAction

    data object DeleteBookDownload : BookDetailsAction

    data class DownloadChapter(
        val index: Int,
    ) : BookDetailsAction

    data class CancelChapterDownload(
        val index: Int,
    ) : BookDetailsAction

    data class DeleteChapterDownload(
        val index: Int,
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
 * A book's page, in colors taken from its cover. While the book loads, the back button and a big
 * loading indicator.
 */
@Composable
internal fun BookDetailsScreen(
    state: BookDetailsUiState,
    onBackClick: () -> Unit,
    onAction: (BookDetailsAction) -> Unit,
    modifier: Modifier = Modifier,
    miniTrailPadding: Dp = 0.dp,
) {
    val audiobook = state.audiobook
    val isLandscape =
        LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    if (audiobook == null) {
        Surface(modifier = modifier.fillMaxSize()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                BookDetailsLoadingIndicator()
            }
            BookDetailsTopBar(title = "", collapsed = false, onBackClick = onBackClick)
        }
        return
    }
    val colorScheme =
        rememberCoverColorScheme(CoverArt(url = audiobook.coverUrl, title = audiobook.title, author = audiobook.author))
    val isDark = MaterialTheme.colorMode.isDark
    // success and warning harmonized with the cover's colors, like the rest of the page
    val extendedColors =
        remember(colorScheme.primary, isDark) { abstrakExtendedColors(colorScheme.primary, isLight = !isDark) }
    MaterialTheme(colorScheme = colorScheme) {
        CompositionLocalProvider(LocalAbstrakExtendedColors provides extendedColors) {
            BookDetailsContent(
                audiobook = audiobook,
                state = state,
                isLandscape = isLandscape,
                onBackClick = onBackClick,
                onAction = onAction,
                modifier = modifier,
                miniTrailPadding = miniTrailPadding,
            )
        }
    }
}

@Composable
private fun BookDetailsContent(
    audiobook: Audiobook,
    state: BookDetailsUiState,
    isLandscape: Boolean,
    onBackClick: () -> Unit,
    onAction: (BookDetailsAction) -> Unit,
    modifier: Modifier = Modifier,
    miniTrailPadding: Dp = 0.dp,
) {
    Surface(modifier = modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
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
