package org.evoionosp.abstrak.presentation.ui.form
import androidx.compose.ui.AndroidComposeUiFlags
import androidx.compose.ui.ExperimentalComposeUiApi

/**
 * Keeps the keyboard up as focus moves from one text field to the next (Next): the next field takes the keyboard over
 * in one step. Compose's out-of-frame handling of text input ends the first field's input before the next one starts,
 * which leaves the keyboard for a moment with no editor; in landscape, where the keyboard then turns to its full-screen
 * mode, it hides. Call it once as the app starts, before any Compose view.
 */
@OptIn(ExperimentalComposeUiApi::class)
fun keepKeyboardBetweenTextFields() {
    AndroidComposeUiFlags.isOutOfFrameSchedulerForTextInputEventsEnabled = false
}
