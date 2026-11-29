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

/**
 * What a long press that copies does: puts a text on the clipboard, with haptic feedback, and with
 * [confirmsCopy] says so in a "Copied" snackbar. That is below Android 13 only: from 13 on the
 * system confirms a copy itself, and the app's would repeat it.
 */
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

/**
 * A long press hands [text] to [copy] ([rememberCopyToClipboard]). Nothing else does anything: a tap
 * shows no ripple and TalkBack finds no click, and a drag still reaches a scrolling parent, which
 * takes it before the press is long. What TalkBack offers for copying is the caller's to add.
 */
internal fun Modifier.copyOnLongPress(
    text: String,
    copy: (String) -> Unit,
): Modifier = pointerInput(text, copy) { detectTapGestures(onLongPress = { copy(text) }) }

/** Whether the app confirms a copy itself: below Android 13, which shows no confirmation of its own. */
internal fun appConfirmsCopy(sdkInt: Int): Boolean = sdkInt < Build.VERSION_CODES.TIRAMISU
