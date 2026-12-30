package org.evoionosp.abstrak.presentation.settings
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import javax.inject.Named
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.evoionosp.abstrak.domain.session.usecase.LogoutUserUseCase
import org.evoionosp.abstrak.domain.session.usecase.ObserveSessionUseCase
import org.evoionosp.abstrak.presentation.ui.action.InFlightActions
import org.evoionosp.abstrak.presentation.ui.message.SnackbarController
import timber.log.Timber

@HiltViewModel
class ProfileViewModel
    @Inject
    constructor(
        observeSessionUseCase: ObserveSessionUseCase,
        private val logoutUserUseCase: LogoutUserUseCase,
        private val snackbar: SnackbarController,
        @param:Named("application_scope") private val applicationScope: CoroutineScope,
        @param:Named("main") private val mainDispatcher: CoroutineDispatcher,
    ) : ViewModel() {
        /**
         * Null while no one is signed in, and until the session is read: read as the view model is made, from memory, so
         * the profile's first frame already has it.
         */
        val uiState: StateFlow<ProfileUiState?> =
            observeSessionUseCase()
                .map { session -> session?.let { ProfileUiState(username = it.username, serverUrl = it.baseUrl) } }
                .stateIn(scope = viewModelScope, started = SharingStarted.Eagerly, initialValue = null)

        private val actions = InFlightActions<Work>(viewModelScope)
        val isLoggingOut: StateFlow<Boolean> =
            actions.running
                .map { Work.LOG_OUT in it }
                .stateIn(viewModelScope, SharingStarted.Eagerly, false)
        private val _loggedOut = Channel<Unit>(Channel.BUFFERED)

        /** A screen rotated during the logout still hears this, where a callback would run the old screen's. */
        val loggedOut: Flow<Unit> = _loggedOut.receiveAsFlow()

        fun logout() {
            actions.track(Work.LOG_OUT) {
                applicationScope.launch(mainDispatcher) {
                    logoutUserUseCase().failures.forEach { Timber.w(it.cause, "Logging out: %s failed", it.step) }
                    snackbar.clear()
                    _loggedOut.send(Unit)
                }
            }
        }

        private enum class Work {
            LOG_OUT,
        }
    }
