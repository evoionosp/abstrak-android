package org.evoionosp.abstrak.presentation.settings
import org.evoionosp.abstrak.domain.settings.AppSettings

/** How far Now Playing's skip buttons jump; how it looks lives under Appearance. */
data class NowPlayingSettingsUiState(
    val skipBackwardSeconds: Int = AppSettings.DEFAULT_SKIP_BACKWARD_SECONDS,
    val skipForwardSeconds: Int = AppSettings.DEFAULT_SKIP_FORWARD_SECONDS,
)

sealed interface NowPlayingSettingsAction {
    data class SkipBackwardChange(
        val seconds: Int,
    ) : NowPlayingSettingsAction

    data class SkipForwardChange(
        val seconds: Int,
    ) : NowPlayingSettingsAction
}
