package org.evoionosp.abstrak.presentation.settings

import org.evoionosp.abstrak.presentation.ui.sync.SyncIndicator

/** [account] is null while no one is signed in. */
data class ProfileSheetUiState(
    val account: ProfileUiState? = null,
    val syncIndicator: SyncIndicator = SyncIndicator.Unknown,
    val isOfflineMode: Boolean = false,
)
