package org.evoionosp.abstrak.presentation.settings
import org.evoionosp.abstrak.domain.settings.AppSettings

/** How far the skip buttons jump, and what the ones outside the app do. How they look lives under Appearance. */
data class NowPlayingSettingsUiState(
    val skipBackwardSeconds: Int = AppSettings.DEFAULT_SKIP_BACKWARD_SECONDS,
    val skipForwardSeconds: Int = AppSettings.DEFAULT_SKIP_FORWARD_SECONDS,
    val mediaButtonsSkipChapters: Boolean = false,
)

sealed interface NowPlayingSettingsAction {
    data class SkipBackwardChange(
        val seconds: Int,
    ) : NowPlayingSettingsAction

    data class SkipForwardChange(
        val seconds: Int,
    ) : NowPlayingSettingsAction

    data class SkipChaptersChange(
        val enabled: Boolean,
    ) : NowPlayingSettingsAction
}
