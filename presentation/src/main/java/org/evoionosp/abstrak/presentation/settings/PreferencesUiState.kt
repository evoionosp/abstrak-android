package org.evoionosp.abstrak.presentation.settings

data class PreferencesUiState(
    val searchAllLibraries: Boolean = true,
)

sealed interface PreferencesAction {
    data object OpenAppearance : PreferencesAction

    data object OpenNowPlaying : PreferencesAction

    data object OpenServerConnection : PreferencesAction

    data object OpenStorageDownloads : PreferencesAction

    data object OpenReportBug : PreferencesAction

    data object OpenPrivacyPolicy : PreferencesAction

    data class SearchAllLibrariesChange(
        val enabled: Boolean,
    ) : PreferencesAction
}
