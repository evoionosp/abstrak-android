package org.evoionosp.abstrak.presentation.ui.clipboard

import android.content.ClipData
import android.os.Build
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalHapticFeedback
import kotlinx.coroutines.launch
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.ui.message.LocalSnackbarController

@Composable
internal fun rememberCopyToClipboard(confirmsCopy: Boolean = appConfirmsCopy(Build.VERSION.SDK_INT)): (String) -> Unit {
    val clipboard = LocalClipboard.current
    val haptics = LocalHapticFeedback.current
    val snackbar = LocalSnackbarController.current
    val scope = rememberCoroutineScope()
    return remember(clipboard, haptics, snackbar, scope, confirmsCopy) {
        { text ->
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            scope.launch {
                clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(text, text)))
                if (confirmsCopy) snackbar.info(R.string.copied)
            }
        }
    }
}

/** TalkBack finds no click here: what it offers for copying is the caller's to add. */
internal fun Modifier.copyOnLongPress(
    text: String,
    copy: (String) -> Unit,
): Modifier = pointerInput(text, copy) { detectTapGestures(onLongPress = { copy(text) }) }

/** Whether the app confirms a copy itself: below Android 13, which shows no confirmation of its own. */
internal fun appConfirmsCopy(sdkInt: Int): Boolean = sdkInt < Build.VERSION_CODES.TIRAMISU
