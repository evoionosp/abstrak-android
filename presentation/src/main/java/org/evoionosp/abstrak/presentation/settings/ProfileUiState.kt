package org.evoionosp.abstrak.presentation.settings

/** The signed-in account, as the profile sheet and the Profile page show it. */
data class ProfileUiState(
    val username: String = "",
    val serverUrl: String = "",
)
