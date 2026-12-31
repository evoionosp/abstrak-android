package org.evoionosp.abstrak.presentation.ui.download

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.dialog.ConfirmDialog
import org.evoionosp.abstrak.presentation.ui.format.formatStorageSize
import org.evoionosp.abstrak.presentation.ui.names.shownNames

@Composable
fun DeleteDownloadTargetDialog(
    target: DeleteDownloadTarget,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    isDeleting: Boolean = false,
) {
    val name =
        when (target) {
            is DeleteDownloadTarget.Chapter -> shownNames().chapter(target.name, target.index)
            is DeleteDownloadTarget.Book -> shownNames().title(target.name)
        }
    if (target !is DeleteDownloadTarget.Chapter || target.sharedWith == 0) {
        DeleteDownloadDialog(
            itemNames = listOf(name),
            freedBytes = target.bytes,
            onConfirm = onConfirm,
            onDismiss = onDismiss,
            isDeleting = isDeleting,
        )
        return
    }
    val freed = formatStorageSize(target.bytes)
    ConfirmDialog(
        title = stringResource(R.string.delete_download_title),
        message =
            if (target.removesWholeBook) {
                stringResource(R.string.delete_chapter_download_whole_book, name, freed)
            } else {
                pluralStringResource(
                    R.plurals.delete_chapter_download_shared,
                    target.sharedWith,
                    name,
                    target.sharedWith,
                    freed,
                )
            },
        confirmLabel = stringResource(R.string.delete_action),
        onConfirm = onConfirm,
        onDismiss = onDismiss,
        destructive = true,
        inProgress = isDeleting,
    )
}
