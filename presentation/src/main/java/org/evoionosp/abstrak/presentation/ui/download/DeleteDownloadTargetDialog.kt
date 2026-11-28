package org.evoionosp.abstrak.presentation.ui.download

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.dialog.ConfirmDialog
import org.evoionosp.abstrak.presentation.ui.format.formatStorageSize

/**
 * Asks before deleting a book's or a chapter's download, saying when a chapter's file holds other
 * chapters too, or the whole book, since deleting it removes theirs.
 */
@Composable
fun DeleteDownloadTargetDialog(
    target: DeleteDownloadTarget,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    if (target !is DeleteDownloadTarget.Chapter || target.sharedWith == 0) {
        DeleteDownloadDialog(
            itemNames = listOf(target.name),
            freedBytes = target.bytes,
            onConfirm = onConfirm,
            onDismiss = onDismiss,
        )
        return
    }
    val freed = formatStorageSize(target.bytes)
    ConfirmDialog(
        title = stringResource(R.string.delete_download_title),
        message =
            if (target.removesWholeBook) {
                stringResource(R.string.delete_chapter_download_whole_book, target.name, freed)
            } else {
                pluralStringResource(
                    R.plurals.delete_chapter_download_shared,
                    target.sharedWith,
                    target.name,
                    target.sharedWith,
                    freed,
                )
            },
        confirmLabel = stringResource(R.string.delete_action),
        onConfirm = onConfirm,
        onDismiss = onDismiss,
        destructive = true,
    )
}
