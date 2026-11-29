package org.evoionosp.abstrak.presentation.settings
import org.evoionosp.abstrak.domain.settings.AppSettings

/**
 * Now Playing's settings, Settings > Preferences > Now Playing: how far its skip buttons jump. How
 * Now Playing looks lives under Appearance.
 */
data class NowPlayingSettingsUiState(
    val skipBackwardSeconds: Int = AppSettings.DEFAULT_SKIP_BACKWARD_SECONDS,
    val skipForwardSeconds: Int = AppSettings.DEFAULT_SKIP_FORWARD_SECONDS,
)

/** A change on the Now Playing settings page. */
sealed interface NowPlayingSettingsAction {
    data class SkipBackwardChange(
        val seconds: Int,
    ) : NowPlayingSettingsAction

    data class SkipForwardChange(
        val seconds: Int,
    ) : NowPlayingSettingsAction
}
