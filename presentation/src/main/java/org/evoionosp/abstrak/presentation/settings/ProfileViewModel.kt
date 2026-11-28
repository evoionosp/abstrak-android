package org.evoionosp.abstrak.presentation.settings
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.evoionosp.abstrak.domain.session.usecase.LogoutUserUseCase
import org.evoionosp.abstrak.domain.session.usecase.ObserveSessionUseCase
import org.evoionosp.abstrak.presentation.ui.message.SnackbarController

/** The signed-in account for the profile sheet and the Profile page, and logging out of it. */
@HiltViewModel
class ProfileViewModel
    @Inject
    constructor(
        observeSessionUseCase: ObserveSessionUseCase,
        private val logoutUserUseCase: LogoutUserUseCase,
        private val snackbar: SnackbarController,
    ) : ViewModel() {
        val uiState: StateFlow<ProfileUiState> =
            observeSessionUseCase()
                .map { session ->
                    ProfileUiState(username = session?.username.orEmpty(), serverUrl = session?.baseUrl.orEmpty())
                }.stateIn(
                    scope = viewModelScope,
                    started = SharingStarted.WhileSubscribed(5_000),
                    initialValue = ProfileUiState(),
                )

        private val _isLoggingOut = MutableStateFlow(false)
        val isLoggingOut: StateFlow<Boolean> = _isLoggingOut.asStateFlow()
        private val _loggedOut = Channel<Unit>(Channel.BUFFERED)

        /**
         * Once the logout finished, for whichever screen shows it then: one rotated during the logout
         * still hears it, where a callback would have run the old screen's.
         */
        val loggedOut: Flow<Unit> = _loggedOut.receiveAsFlow()

        fun logout() {
            if (_isLoggingOut.value) return
            viewModelScope.launch {
                _isLoggingOut.value = true
                try {
                    logoutUserUseCase()
                } finally {
                    _isLoggingOut.value = false
                }
                // nothing shown for the account that left stays on screen, its Undo least of all
                snackbar.clear()
                _loggedOut.send(Unit)
            }
        }
    }
