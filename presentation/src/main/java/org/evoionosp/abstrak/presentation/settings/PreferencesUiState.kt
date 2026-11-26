package org.evoionosp.abstrak.presentation.settings

/** The setting the Preferences page shows inline: Search. */
data class PreferencesUiState(
    val searchAllLibraries: Boolean = true,
)

/** What the Preferences page asks for: a page to open, or a setting to change. */
sealed interface PreferencesAction {
    data object OpenAppearance : PreferencesAction

    data object OpenNowPlaying : PreferencesAction

    data object OpenServerConnection : PreferencesAction

    data object OpenStorageDownloads : PreferencesAction

    data class SearchAllLibrariesChange(
        val enabled: Boolean,
    ) : PreferencesAction
}
