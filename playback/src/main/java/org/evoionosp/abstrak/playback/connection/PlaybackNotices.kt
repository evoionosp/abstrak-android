package org.evoionosp.abstrak.playback.connection

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.receiveAsFlow
import org.evoionosp.abstrak.playback.PlaybackNotice

/** What the player tells the app. News of the moment is told to whoever listens then; the rest waits to be heard. */
internal class PlaybackNotices {
    private val lasting = Channel<PlaybackNotice>(Channel.BUFFERED)
    private val momentary = MutableSharedFlow<PlaybackNotice>(extraBufferCapacity = MOMENTARY_BUFFER)
    val all: Flow<PlaybackNotice> = merge(lasting.receiveAsFlow(), momentary)

    fun tell(notice: PlaybackNotice) {
        if (notice.isNewsOfTheMoment) momentary.tryEmit(notice) else lasting.trySend(notice)
    }

    private companion object {
        const val MOMENTARY_BUFFER = 4
    }
}
