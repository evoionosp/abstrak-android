package org.evoionosp.abstrak.presentation.settings
import org.evoionosp.abstrak.domain.settings.AppSettings

/** Now Playing's settings, Settings > Preferences > Now Playing. */
data class NowPlayingSettingsUiState(
    val showBookProgress: Boolean = false,
    val useWavySeekBar: Boolean = true,
    val skipBackwardSeconds: Int = AppSettings.DEFAULT_SKIP_BACKWARD_SECONDS,
    val skipForwardSeconds: Int = AppSettings.DEFAULT_SKIP_FORWARD_SECONDS,
)

/** A change on the Now Playing settings page. */
sealed interface NowPlayingSettingsAction {
    /** Whether Now Playing shows the whole-book progress bar under the cover. */
    data class BookProgressChange(
        val enabled: Boolean,
    ) : NowPlayingSettingsAction

    /** Whether Now Playing's seek bar is the wavy one or a standard slider. */
    data class WavySeekBarChange(
        val enabled: Boolean,
    ) : NowPlayingSettingsAction

    data class SkipBackwardChange(
        val seconds: Int,
    ) : NowPlayingSettingsAction

    data class SkipForwardChange(
        val seconds: Int,
    ) : NowPlayingSettingsAction
}
