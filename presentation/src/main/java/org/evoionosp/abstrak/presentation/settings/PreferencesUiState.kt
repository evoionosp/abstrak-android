package org.evoionosp.abstrak.presentation.settings
import org.evoionosp.abstrak.domain.settings.AppSettings

/** The settings the Preferences page shows inline: Now Playing and Search. */
data class PreferencesUiState(
    val searchAllLibraries: Boolean = true,
    val showNowPlayingBookProgress: Boolean = false,
    val useWavySeekBar: Boolean = true,
    val skipBackwardSeconds: Int = AppSettings.DEFAULT_SKIP_BACKWARD_SECONDS,
    val skipForwardSeconds: Int = AppSettings.DEFAULT_SKIP_FORWARD_SECONDS,
)

/** What the Preferences page asks for: a page to open, or a setting to change. */
sealed interface PreferencesAction {
    data object OpenAppearance : PreferencesAction

    data object OpenServerConnection : PreferencesAction

    data object OpenStorageDownloads : PreferencesAction

    data class SearchAllLibrariesChange(
        val enabled: Boolean,
    ) : PreferencesAction

    /** Whether Now Playing shows the whole-book progress bar under the cover. */
    data class NowPlayingBookProgressChange(
        val enabled: Boolean,
    ) : PreferencesAction

    /** Whether Now Playing's seek bar is the wavy one or a standard slider. */
    data class WavySeekBarChange(
        val enabled: Boolean,
    ) : PreferencesAction

    data class SkipBackwardChange(
        val seconds: Int,
    ) : PreferencesAction

    data class SkipForwardChange(
        val seconds: Int,
    ) : PreferencesAction
}
