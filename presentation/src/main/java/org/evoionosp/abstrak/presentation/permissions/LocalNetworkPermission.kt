package org.evoionosp.abstrak.presentation.permissions
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.evoionosp.abstrak.domain.server.localnetwork.LocalNetworkAccess
import org.evoionosp.abstrak.domain.server.localnetwork.LocalNetworkLaunchAsk
import org.evoionosp.abstrak.domain.session.usecase.ObserveSessionUseCase
import org.evoionosp.abstrak.presentation.ui.action.InFlightActions
import org.evoionosp.abstrak.presentation.ui.event.ObserveAsEvents
import org.evoionosp.abstrak.presentation.ui.localnetwork.LocalNetworkAnswer
import org.evoionosp.abstrak.presentation.ui.localnetwork.LocalNetworkAsk
import org.evoionosp.abstrak.presentation.ui.localnetwork.LocalNetworkPrompt
import org.evoionosp.abstrak.presentation.ui.localnetwork.LocalNetworkRequest
import org.evoionosp.abstrak.presentation.ui.localnetwork.openAppSettings
import org.evoionosp.abstrak.presentation.ui.localnetwork.rememberAndroidWouldAsk
import org.evoionosp.abstrak.presentation.ui.localnetwork.rememberLocalNetworkAccessRequest

/**
 * Local network access for the whole app, signed in: Android's dialog at a launch when the server is on the local
 * network and access is missing ([LocalNetworkLaunchAsk]), and the prompt each time Android starts holding back the
 * app's requests to the server, whose Allow asks again; the sign-in screen asks for itself. Only after the first frame:
 * the app shell composes it once the splash is gone.
 */
@Composable
fun LocalNetworkPermissionEffect(viewModel: LocalNetworkPermissionViewModel) {
    val context = LocalContext.current
    val askAndroid = rememberLocalNetworkAccessRequest(viewModel::onAnswer)
    val androidWouldAsk = rememberAndroidWouldAsk()
    ObserveAsEvents(viewModel.dialogs) { askAndroid() }
    ObserveAsEvents(viewModel.settingsRequests) { context.openAppSettings() }
    LifecycleResumeEffect(viewModel) {
        viewModel.onResumed(androidWouldAsk = androidWouldAsk())
        onPauseOrDispose { }
    }
}

@HiltViewModel
class LocalNetworkPermissionViewModel
    @Inject
    constructor(
        private val access: LocalNetworkAccess,
        private val launchAsk: LocalNetworkLaunchAsk,
        private val prompt: LocalNetworkPrompt,
        observeSession: ObserveSessionUseCase,
    ) : ViewModel() {
        private val _launchAskSettled = MutableStateFlow(false)

        /** Whether this launch's own ask is over, or wasn't due: Android shows one permission dialog at a time. */
        val launchAskSettled: StateFlow<Boolean> = _launchAskSettled.asStateFlow()
        private val ask = LocalNetworkAsk(access, viewModelScope)

        /** Each ask for Android's dialog, for the app shell to show. */
        val dialogs: Flow<Unit> = ask.dialogs

        /** Each time the prompt sends the user to the app's settings, as Android won't ask again. */
        val settingsRequests: Flow<Unit> = ask.settingsRequests
        private val actions = InFlightActions<LocalNetworkRequest>(viewModelScope)

        init {
            viewModelScope.launch {
                if (launchAsk.isDue()) {
                    launchAsk.onAsked()
                    ask.ask()
                }
                _launchAskSettled.value = true
            }
            viewModelScope.launch {
                combine(
                    access.refusing,
                    launchAskSettled,
                    observeSession().map { it != null },
                ) { refusing, settled, signedIn ->
                    refusing && settled && signedIn
                }.distinctUntilChanged()
                    .filter { it }
                    .collect { prompt.show(REFUSED) }
            }
            viewModelScope.launch {
                prompt.requests.collect { request ->
                    when (request) {
                        LocalNetworkRequest.DIALOG -> askFromPrompt()
                        LocalNetworkRequest.SETTINGS -> ask.openSettings()
                    }
                }
            }
        }

        private fun askFromPrompt() {
            actions.launch(LocalNetworkRequest.DIALOG) {
                val answer = ask.ask()
                when {
                    answer.granted -> Unit

                    // Android turned the prompt's Allow down itself: its settings, on that same tap
                    answer.answeredWithoutDialog -> ask.openSettings()

                    // the dialog put away twice: the prompt now leads to the settings
                    !answer.wouldAskBefore && !answer.willAskAgain -> prompt.show(REFUSED)
                }
            }
        }

        fun onAnswer(answer: LocalNetworkAnswer) = ask.onAnswer(answer)

        /** The app is on screen again: the user may have changed access in its settings. */
        fun onResumed(androidWouldAsk: Boolean = false) = ask.onResumed(androidWouldAsk)

        private companion object {
            const val REFUSED = "Server request"
        }
    }
