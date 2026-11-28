package org.evoionosp.abstrak.presentation.ui.bookmark

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalResources
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import org.evoionosp.abstrak.presentation.ui.message.LocalSnackbarController
import org.evoionosp.abstrak.presentation.ui.message.SnackbarMessage
import org.evoionosp.abstrak.presentation.ui.message.showMessage

/**
 * Shows a screen's bookmark messages ([BookmarkListController.messages]): in its bookmarks
 * sheet's own snackbar host while [sheetOpen], since a modal sheet covers the app's, else in the
 * app's.
 */
@Composable
fun ShowBookmarkMessages(
    messages: Flow<SnackbarMessage>,
    sheetOpen: Boolean,
    sheetSnackbar: SnackbarHostState,
) {
    val appSnackbar = LocalSnackbarController.current
    val resources = LocalResources.current
    val inSheet by rememberUpdatedState(sheetOpen)
    LaunchedEffect(messages) {
        messages.collectLatest { message ->
            if (inSheet) sheetSnackbar.showMessage(message, resources) else appSnackbar.show(message)
        }
    }
}
