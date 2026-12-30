package org.evoionosp.abstrak.presentation.player
import androidx.annotation.StringRes
import androidx.compose.material3.SnackbarDuration
import org.evoionosp.abstrak.playback.PlaybackFailure
import org.evoionosp.abstrak.playback.PlaybackNotice
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.snackbar.SnackbarType
import org.evoionosp.abstrak.presentation.ui.format.toDurationLabel
import org.evoionosp.abstrak.presentation.ui.message.ShownErrors
import org.evoionosp.abstrak.presentation.ui.message.SnackbarAction
import org.evoionosp.abstrak.presentation.ui.message.SnackbarMessage
import org.evoionosp.abstrak.presentation.ui.message.UiText

/** The message for the notice; [goTo] takes the book back to a place from another device, when it's offered. */
internal fun PlaybackNotice.toSnackbarMessage(goTo: (audiobookId: String, seconds: Double) -> Unit): SnackbarMessage =
    when (this) {
        is PlaybackNotice.CouldNotPlay -> {
            SnackbarMessage(UiText.Resource(failure.couldNotPlayText()), SnackbarType.ERROR)
        }

        is PlaybackNotice.Stopped -> {
            SnackbarMessage(UiText.Resource(failure.stoppedText()), SnackbarType.ERROR)
        }

        is PlaybackNotice.MovedToServerProgress -> {
            val position = positionSeconds.toLong().toDurationLabel()
            val text = UiText.Resource(R.string.player_moved_to_server_progress, listOf(position))
            SnackbarMessage(text, SnackbarType.INFO)
        }

        is PlaybackNotice.JumpedAheadToServerPlace -> {
            val position = positionSeconds.toLong().toDurationLabel()
            val text = UiText.Resource(R.string.player_jumped_to_server_place, listOf(position))
            SnackbarMessage(text, SnackbarType.INFO)
        }

        PlaybackNotice.StreamTrouble -> {
            SnackbarMessage(UiText.Resource(R.string.player_stream_trouble), SnackbarType.WARNING)
        }

        is PlaybackNotice.ServerPlaceBehind -> {
            val position = positionSeconds.toLong().toDurationLabel()
            val goThere =
                SnackbarAction(
                    UiText.Resource(R.string.player_go_to_server_place),
                ) { goTo(audiobookId, positionSeconds) }
            SnackbarMessage(
                text = UiText.Resource(R.string.player_server_place_behind, listOf(position)),
                type = SnackbarType.INFO,
                duration = SnackbarDuration.Long,
                action = goThere,
            )
        }
    }

/** Playback that failed as Android 17 holds back the app's requests to a server on the local network: the prompt says so. */
internal val PlaybackNotice.needsLocalNetworkAccess: Boolean
    get() =
        (this as? PlaybackNotice.CouldNotPlay)?.failure == PlaybackFailure.LOCAL_NETWORK_ACCESS ||
            (this as? PlaybackNotice.Stopped)?.failure == PlaybackFailure.LOCAL_NETWORK_ACCESS

/**
 * A place from another device, and loading trouble the book plays on through, are news only as they come: they show
 * while the app is on screen, or not at all.
 */
internal val PlaybackNotice.isNewsOfTheMoment: Boolean
    get() =
        this is PlaybackNotice.MovedToServerProgress ||
            this is PlaybackNotice.JumpedAheadToServerPlace ||
            this is PlaybackNotice.ServerPlaceBehind ||
            this == PlaybackNotice.StreamTrouble

/** The breadcrumb for a notice the player shows: what failed, and whether it was starting or playing. */
internal fun PlaybackNotice.recordShown() {
    when (this) {
        is PlaybackNotice.CouldNotPlay -> ShownErrors.error(failure.name, "Playback start")

        is PlaybackNotice.Stopped -> ShownErrors.error(failure.name, "Playback")

        PlaybackNotice.StreamTrouble -> ShownErrors.warning("STREAM_TROUBLE", "Playback")

        is PlaybackNotice.MovedToServerProgress,
        is PlaybackNotice.JumpedAheadToServerPlace,
        is PlaybackNotice.ServerPlaceBehind,
        -> Unit
    }
}

@StringRes
private fun PlaybackFailure.couldNotPlayText(): Int =
    when (this) {
        PlaybackFailure.OFFLINE -> R.string.player_error_offline
        PlaybackFailure.SERVER -> R.string.player_error_server
        PlaybackFailure.LOCAL_NETWORK_ACCESS -> R.string.local_network_needed
        PlaybackFailure.NO_AUDIO -> R.string.player_error_no_audio
        PlaybackFailure.NOT_FOUND -> R.string.player_error_not_found
        PlaybackFailure.UNKNOWN -> R.string.player_error_unknown
    }

@StringRes
private fun PlaybackFailure.stoppedText(): Int =
    when (this) {
        PlaybackFailure.OFFLINE -> R.string.player_error_offline
        PlaybackFailure.SERVER -> R.string.player_stopped_server
        PlaybackFailure.LOCAL_NETWORK_ACCESS -> R.string.local_network_needed
        PlaybackFailure.NO_AUDIO, PlaybackFailure.NOT_FOUND, PlaybackFailure.UNKNOWN -> R.string.player_stopped_unknown
    }
