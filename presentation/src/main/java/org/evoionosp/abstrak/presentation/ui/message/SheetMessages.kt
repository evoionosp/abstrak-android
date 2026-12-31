package org.evoionosp.abstrak.presentation.ui.message

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalResources
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest

/** Shows what a sheet's work says in its own snackbar host while [sheetOpen], since it covers the app's; else in that. */
@Composable
fun ShowSheetMessages(
    messages: Flow<SnackbarMessage>,
    sheetOpen: Boolean,
    sheetSnackbar: SnackbarHostState,
) {
    val appSnackbar = LocalSnackbarController.current
    val resources = LocalResources.current
    val inSheet by rememberUpdatedState(sheetOpen)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(messages, lifecycle) {
        // only while the screen is showing: a message isn't spent unseen in the background
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            messages.collectLatest { message ->
                if (inSheet) sheetSnackbar.showMessage(message, resources) else appSnackbar.show(message)
            }
        }
    }
}
