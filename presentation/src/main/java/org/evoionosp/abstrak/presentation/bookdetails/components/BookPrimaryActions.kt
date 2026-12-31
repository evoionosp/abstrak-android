package org.evoionosp.abstrak.presentation.bookdetails.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.OfflinePin
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SplitButtonDefaults
import androidx.compose.material3.SplitButtonLayout
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.bookdetails.BookDetailsAction
import org.evoionosp.abstrak.presentation.bookdetails.BookDetailsUiState
import org.evoionosp.abstrak.presentation.bookdetails.DetailsState
import org.evoionosp.abstrak.presentation.bookdetails.offlineNotice
import org.evoionosp.abstrak.presentation.ui.download.DownloadButtonStatus
import org.evoionosp.abstrak.presentation.ui.download.DownloadUiState
import org.evoionosp.abstrak.presentation.ui.format.toDurationLabel

private val PrimaryActionHeight = ButtonDefaults.MediumContainerHeight

@Composable
internal fun BookPrimaryActions(
    state: BookDetailsUiState,
    onAction: (BookDetailsAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PlayAndDownload(state = state, onAction = onAction)
            offlineNotice(state)?.let { notice ->
                Text(
                    text = notice,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
            }
            ProgressActions(state = state, onAction = onAction)
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PlayAndDownload(
    state: BookDetailsUiState,
    onAction: (BookDetailsAction) -> Unit,
) {
    val height = PrimaryActionHeight
    val (icon, label) =
        when {
            // the book playing here pauses where it is, the page staying open
            state.isPlaying -> {
                Icons.Rounded.Pause to stringResource(R.string.now_playing_pause)
            }

            state.isFinished -> {
                Icons.Rounded.Replay to stringResource(R.string.book_details_listen_again)
            }

            state.hasProgress -> {
                Icons.Rounded.PlayArrow to
                    stringResource(
                        R.string.book_details_continue_from,
                        state.progressSeconds.toLong().toDurationLabel(),
                    )
            }

            else -> {
                Icons.Rounded.PlayArrow to stringResource(R.string.play)
            }
        }
    SplitButtonLayout(
        leadingButton = {
            SplitButtonDefaults.LeadingButton(
                onClick = { onAction(if (state.isPlaying) BookDetailsAction.Pause else BookDetailsAction.Play) },
                enabled = state.isPlaying || state.canPlay,
                modifier = Modifier.fillMaxWidth(),
                shapes = SplitButtonDefaults.leadingButtonShapesFor(height),
                contentPadding = SplitButtonDefaults.leadingButtonContentPaddingFor(height),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(ButtonDefaults.iconSizeFor(height)),
                )
                Spacer(modifier = Modifier.width(ButtonDefaults.iconSpacingFor(height)))
                Text(
                    text = label,
                    style = ButtonDefaults.textStyleFor(height),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        trailingButton = {
            // a download needs the book's tracks, which come with its details, and the server; offline, a download
            // under way can still be cancelled, and a downloaded book deleted
            BookDownloadButton(
                download = state.bookDownload,
                enabled =
                    state.details == DetailsState.LOADED &&
                        (state.canDownload || state.bookDownload.status != DownloadButtonStatus.NOT_DOWNLOADED),
                onAction = onAction,
            )
        },
        modifier = Modifier.fillMaxWidth().heightIn(min = height),
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun BookDownloadButton(
    download: DownloadUiState,
    enabled: Boolean,
    onAction: (BookDetailsAction) -> Unit,
) {
    val height = PrimaryActionHeight
    val iconSize = ButtonDefaults.iconSizeFor(height)
    SplitButtonDefaults.TrailingButton(
        onClick = {
            onAction(
                when (download.status) {
                    DownloadButtonStatus.NOT_DOWNLOADED -> BookDetailsAction.DownloadBook
                    DownloadButtonStatus.DOWNLOADING -> BookDetailsAction.CancelBookDownload
                    DownloadButtonStatus.DOWNLOADED -> BookDetailsAction.DeleteBookDownload
                },
            )
        },
        enabled = enabled,
        shapes = SplitButtonDefaults.trailingButtonShapesFor(height),
        contentPadding = SplitButtonDefaults.trailingButtonContentPaddingFor(height),
    ) {
        when (download.status) {
            DownloadButtonStatus.NOT_DOWNLOADED -> {
                Icon(
                    imageVector = Icons.Rounded.Download,
                    contentDescription = stringResource(R.string.book_details_download_book),
                    modifier = Modifier.size(iconSize),
                )
            }

            DownloadButtonStatus.DOWNLOADING -> {
                Box(modifier = Modifier.size(iconSize), contentAlignment = Alignment.Center) {
                    val color = LocalContentColor.current
                    val progress = download.progressFraction
                    if (progress != null) {
                        CircularProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.size(iconSize),
                            color = color,
                            trackColor = color.copy(alpha = 0.3f),
                            strokeWidth = 2.5.dp,
                        )
                    } else {
                        CircularProgressIndicator(
                            modifier = Modifier.size(iconSize),
                            color = color,
                            trackColor = color.copy(alpha = 0.3f),
                            strokeWidth = 2.5.dp,
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.cancel_download),
                        modifier = Modifier.size(12.dp),
                    )
                }
            }

            DownloadButtonStatus.DOWNLOADED -> {
                Icon(
                    imageVector = Icons.Rounded.OfflinePin,
                    contentDescription = stringResource(R.string.downloaded_delete_action),
                    modifier = Modifier.size(iconSize),
                )
            }
        }
    }
}
