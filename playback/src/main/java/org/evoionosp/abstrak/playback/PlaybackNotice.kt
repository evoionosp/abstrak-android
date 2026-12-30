package org.evoionosp.abstrak.playback

enum class PlaybackFailure {
    OFFLINE,
    SERVER,

    /** The server is on the local network, and Android 17 holds back the app's requests to it. */
    LOCAL_NETWORK_ACCESS,
    NO_AUDIO,
    NOT_FOUND,
    UNKNOWN,
}

sealed interface PlaybackNotice {
    data class CouldNotPlay(
        val failure: PlaybackFailure,
    ) : PlaybackNotice

    data class Stopped(
        val failure: PlaybackFailure,
    ) : PlaybackNotice

    /** A paused book moved to a newer place from another device. */
    data class MovedToServerProgress(
        val positionSeconds: Double,
    ) : PlaybackNotice

    /** A book playing jumped ahead to where it was listened to on another device, which the server said late. */
    data class JumpedAheadToServerPlace(
        val positionSeconds: Double,
    ) : PlaybackNotice

    /** A book playing stayed ahead of where it was listened to on another device, which is offered to go back to. */
    data class ServerPlaceBehind(
        val audiobookId: String,
        val positionSeconds: Double,
    ) : PlaybackNotice

    /** The book plays on from what it has, but loading more of it has failed for a while ([StreamHealth]). */
    data object StreamTrouble : PlaybackNotice
}
