package org.evoionosp.abstrak.presentation.ui.message
import androidx.annotation.StringRes
import androidx.compose.material3.SnackbarDuration
import androidx.compose.runtime.staticCompositionLocalOf
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import org.evoionosp.abstrak.presentation.designsystem.component.snackbar.SnackbarType

data class SnackbarMessage(
    val text: UiText,
    val type: SnackbarType = SnackbarType.INFO,
    val duration: SnackbarDuration = SnackbarDuration.Short,
    val action: SnackbarAction? = null,
)

/** A button on a snackbar ("Undo", "Rename") and what tapping it does. */
class SnackbarAction(
    val label: UiText,
    val onAction: () -> Unit,
)

@Singleton
class SnackbarController
    @Inject
    constructor() {
        private val queue = Channel<SnackbarMessage>(Channel.BUFFERED)
        val messages: Flow<SnackbarMessage> = queue.receiveAsFlow()
        private val clearCount = MutableStateFlow(0)

        /** Moves on with every [clear]: the app's snackbar host dismisses what it shows then. */
        val clears: StateFlow<Int> = clearCount.asStateFlow()

        fun show(message: SnackbarMessage) {
            queue.trySend(message)
        }

        /**
         * Drops every message still waiting and dismisses the one showing, with its action: after a
         * logout, an Undo or Rename made for the account that left mustn't stay on screen.
         */
        fun clear() {
            while (queue.tryReceive().isSuccess) Unit
            clearCount.update { it + 1 }
        }

        fun info(text: UiText) = show(SnackbarMessage(text, SnackbarType.INFO))

        fun success(text: UiText) = show(SnackbarMessage(text, SnackbarType.SUCCESS))

        fun warning(text: UiText) = show(SnackbarMessage(text, SnackbarType.WARNING))

        fun error(text: UiText) = show(SnackbarMessage(text, SnackbarType.ERROR))

        fun info(
            @StringRes id: Int,
        ) = info(UiText.Resource(id))

        fun success(
            @StringRes id: Int,
        ) = success(UiText.Resource(id))

        fun warning(
            @StringRes id: Int,
        ) = warning(UiText.Resource(id))

        fun error(
            @StringRes id: Int,
        ) = error(UiText.Resource(id))
    }

val LocalSnackbarController =
    staticCompositionLocalOf<SnackbarController> {
        error("No SnackbarController provided")
    }
