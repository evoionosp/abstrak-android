package org.evoionosp.abstrak.presentation.ui.localnetwork
import androidx.compose.material3.SnackbarDuration
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.receiveAsFlow
import org.evoionosp.abstrak.domain.server.localnetwork.LocalNetworkAccess
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.snackbar.SnackbarType
import org.evoionosp.abstrak.presentation.ui.message.ShownErrors
import org.evoionosp.abstrak.presentation.ui.message.SnackbarAction
import org.evoionosp.abstrak.presentation.ui.message.SnackbarController
import org.evoionosp.abstrak.presentation.ui.message.SnackbarMessage
import org.evoionosp.abstrak.presentation.ui.message.UiText

/** What the prompt's action asks the app shell for. */
enum class LocalNetworkRequest {
    /** Android's dialog. */
    DIALOG,

    /** The app's settings page: Android won't show its dialog again. */
    SETTINGS,
}

/**
 * Asks for local network access while Android 17 holds back the app's requests to a server on the local network: a
 * snackbar that says so, with Allow, which the app shell answers with Android's dialog, or Open settings, for the app's
 * settings page, once Android won't ask again ([LocalNetworkAccess.androidWontAsk]). It shows only while access is
 * missing: a grant drops a prompt still to show, and dismisses one that shows.
 */
@Singleton
class LocalNetworkPrompt
    @Inject
    constructor(
        private val snackbar: SnackbarController,
        private val access: LocalNetworkAccess,
    ) {
        private val pending = Channel<LocalNetworkRequest>(Channel.CONFLATED)

        /** What the user tapped, for the app shell to carry out. */
        val requests: Flow<LocalNetworkRequest> = pending.receiveAsFlow()

        /** Shows the prompt; [where] is what it answers, for the breadcrumb. */
        suspend fun show(where: String) {
            val androidWontAsk = access.androidWontAsk.first()
            ShownErrors.warning("LOCAL_NETWORK_ACCESS", where)
            val request = if (androidWontAsk) LocalNetworkRequest.SETTINGS else LocalNetworkRequest.DIALOG
            val label = if (androidWontAsk) R.string.local_network_open_settings else R.string.local_network_allow
            snackbar.show(
                SnackbarMessage(
                    text = UiText.Resource(R.string.local_network_needed),
                    type = SnackbarType.WARNING,
                    duration = SnackbarDuration.Long,
                    action = SnackbarAction(UiText.Resource(label)) { pending.trySend(request) },
                    // shown only while access is missing: one granted in the settings is read afresh as it would show
                    withdrawn =
                        flow {
                            access.recheck()
                            emitAll(access.granted)
                        },
                ),
            )
        }
    }
