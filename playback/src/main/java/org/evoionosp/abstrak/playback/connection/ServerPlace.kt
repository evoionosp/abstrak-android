package org.evoionosp.abstrak.playback.connection

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.evoionosp.abstrak.domain.audiobook.playback.LateServerPlace
import org.evoionosp.abstrak.playback.PlaybackNotice
import timber.log.Timber

/**
 * Where the server has the loaded [book]: another device may have moved it on while it was away or paused here. A newer
 * place moves the book by [LateServerPlace]'s rule, whenever it comes, until the listener picks a place of their own.
 */
internal class ServerPlace(
    private val book: LoadedBook,
    private val player: BookPlayer,
    private val saver: ProgressSaver,
    private val requests: ServerPlaceRequests,
    private val tell: (PlaybackNotice) -> Unit,
) {
    /** The server is asked as the book is at [startedFrom], and its [answer] is to come. */
    private class Question(
        val startedFrom: PlaybackProgress,
        val answer: Deferred<PlaybackProgress?>,
        val askedAtMs: Long,
    ) {
        /** The seek skip made before the answer came, whose place it settles instead. */
        var skip: HeldSkip? = null
    }

    /** A seek skip [from] a place the book paused at long ago: it has landed, and is saved once [settling] is done. */
    private class HeldSkip(
        val from: PlaybackProgress,
        val settling: Job,
    )

    /** Follows an answer that comes after the book started. */
    private var late: Job? = null

    /** What Play, or a play from outside the app, asked after a long pause. */
    private var longPauseQuestion: Question? = null
    private var heldSkip: HeldSkip? = null
    private var playWait: Job? = null

    /** Play waits for the server's place: the player shows it as buffering. */
    var isPlayWaiting = false
        private set

    /** The book is where the server's place put it, unmoved since: saving would only echo it, stamped now. */
    private var isWhereServerPutIt = false

    /** Whether the book's place isn't to be saved now: it's the server's own, or a skip that waits for the server. */
    val holdsSaves: Boolean get() = isWhereServerPutIt || heldSkip != null

    /** The book plays on: its place is this device's again. */
    fun onPlayed() {
        isWhereServerPutIt = false
    }

    /**
     * Follows the device's [records] of the book: a newer place that a refresh, or a queued save's check, brings from
     * another device moves the book while it's paused, by the rule of a late place, this phone's own saves coming back
     * excepted. Playing, it's the newest listening.
     */
    fun followRecords(records: Flow<PlaybackProgress>) {
        book.scope.launch { records.collect(::onRecord) }
    }

    private fun onRecord(record: PlaybackProgress) {
        val controller = player.controller ?: return
        if (book.isResuming || player.state.value.isPreparing) return
        if (controller.playWhenReady || controller.isPlaying) return
        // the server's answer to a skip after a long pause settles the place
        if (heldSkip != null) return
        val here = player.place()
        val place = LateServerPlace.of(here, record, book.ownSaves, isPlaying = false, here.currentTimeSeconds)
        if (place !is LateServerPlace.Move) return
        moveThere(place.seconds)
        player.markPlaceUpdated(record.lastUpdateMillis)
        announce(place)
    }

    /**
     * Follows the server's [answer] for the book started from [startedFrom], the device's place. It counts while the
     * book is where it started or has played on from there, however slow the server is: a seek, a skip or another book
     * ends it.
     */
    fun followLate(
        startedFrom: PlaybackProgress,
        answer: Deferred<PlaybackProgress?>,
    ) = followLate(Question(startedFrom, answer, player.clock.nowMillis()))

    private fun followLate(question: Question) {
        late?.cancel()
        late =
            book.scope.launch {
                try {
                    question.answer.await()?.let { onLate(question, it) }
                } finally {
                    // a skip that took the answer over settles the place with it
                    if (question.skip == null) question.answer.cancel()
                }
            }
    }

    private fun onLate(
        question: Question,
        server: PlaybackProgress,
    ) {
        val controller = player.controller ?: return
        if (book.isResuming || player.state.value.isPreparing) return
        val saves = book.ownSaves
        val here = player.bookSeconds()
        val place = LateServerPlace.of(question.startedFrom, server, saves, controller.isPlaying, here)
        if (place == LateServerPlace.Ignore) return
        place.movesTo()?.let { seconds ->
            moveThere(seconds)
            // a save sent since the server was asked replaced its place there: it's saved again, or it would be lost
            if (saves.any { it.lastUpdateMillis >= question.askedAtMs }) {
                isWhereServerPutIt = false
                saver.save()
            }
        }
        announce(place)
        player.markPlaceUpdated(server.lastUpdateMillis)
    }

    /** A late answer moves nothing any more. */
    fun dropLate() {
        late?.cancel()
    }

    /** Moves the book to a place the server has already, dated when it was listened to: nothing is saved. */
    private fun moveThere(seconds: Double) {
        player.moveTo(seconds)
        isWhereServerPutIt = true
        Timber.i("Book %s moved to the server's place, %d s", book.id, seconds.toLong())
    }

    private fun LateServerPlace.movesTo(): Double? =
        when (this) {
            is LateServerPlace.Move -> seconds
            is LateServerPlace.JumpAhead -> seconds
            is LateServerPlace.OfferBehind, LateServerPlace.Ignore -> null
        }

    private fun announce(place: LateServerPlace) {
        when (place) {
            is LateServerPlace.Move -> {
                tell(PlaybackNotice.MovedToServerProgress(place.seconds))
            }

            is LateServerPlace.JumpAhead -> {
                tell(PlaybackNotice.JumpedAheadToServerPlace(place.seconds))
            }

            is LateServerPlace.OfferBehind -> {
                Timber.i("Book %s stays ahead of the server's place, %d s", book.id, place.seconds.toLong())
                tell(PlaybackNotice.ServerPlaceBehind(book.id, place.seconds))
            }

            LateServerPlace.Ignore -> {
                Unit
            }
        }
    }

    /**
     * Plays the book: at once, but for after a long pause, when the server is asked first, as a load asks it, for at
     * most [ServerPlaceRequests.waitMillis], the wait showing as buffering. Its newer place moves the book before it
     * plays; one that comes after the wait counts as a late place. A skip still waiting for the server settles first.
     */
    fun play() {
        if (playWait?.isActive == true) return
        val skip = heldSkip
        when {
            skip != null -> playAfter { withTimeoutOrNull(requests.waitMillis()) { skip.settling.join() } }
            book.isPausedLongAgo(player.clock.nowMillis()) -> playAfterLongPause()
            else -> player.play()
        }
    }

    private fun playAfterLongPause() {
        val question = askAfterLongPause() ?: return player.play()
        playAfter {
            var isHandedOn = false
            try {
                val inTime = requests.inTime(question.answer)
                val skip = question.skip
                if (skip != null) {
                    // an answer in time settles the skip's place before the book plays
                    if (inTime != null) skip.settling.join()
                } else if (inTime != null) {
                    inTime.place?.let { onLate(question, it) }
                } else {
                    followLate(question)
                    isHandedOn = true
                }
            } finally {
                if (!isHandedOn && question.skip == null) question.answer.cancel()
            }
        }
    }

    /** Plays once [settle] is done with the place, the wait showing as buffering. */
    private fun playAfter(settle: suspend () -> Unit) {
        book.pausedAtMs = null
        isPlayWaiting = true
        player.refresh()
        playWait =
            book.scope.launch {
                try {
                    settle()
                    isPlayWaiting = false
                    player.play()
                } finally {
                    isPlayWaiting = false
                    player.refresh()
                }
            }
    }

    /** Ends Play's wait for the server's place, [thenPlay] from where the book is: a place picked plays, a pause not. */
    fun endPlayWait(thenPlay: Boolean) {
        val wait = playWait?.takeIf { it.isActive } ?: return
        playWait = null
        longPauseQuestion = null
        wait.cancel()
        isPlayWaiting = false
        player.refresh()
        if (thenPlay) player.play()
    }

    /** A controller outside the app played the book after a long pause: the server is asked too, without waiting. */
    fun onPlayedAfterLongPause() {
        // a skip after the long pause already asked: its answer settles the place
        if (heldSkip != null || book.isResuming || player.state.value.isPreparing) return
        askAfterLongPause()?.let(::followLate)
    }

    private fun askAfterLongPause(): Question? {
        val startedFrom = player.place()
        val answer = requests.ask(book.id) ?: return null
        return Question(startedFrom, answer, player.clock.nowMillis()).also { longPauseQuestion = it }
    }

    /**
     * The listener moved the book; [skippedFrom] is where it was, for a seek skip. Returns whether the save of it waits
     * for the server: it does for a skip from a place the book paused at long ago ([holdSkip]). Otherwise the server's
     * answer still to come, if any, moves nothing, and a skip's wait for it ends.
     */
    fun onMoved(skippedFrom: PlaybackProgress?): Boolean {
        isWhereServerPutIt = false
        // decided first, so a skip can take the answer over before the late place lets it go
        val waits = skippedFrom != null && holdSkip(skippedFrom)
        late?.cancel()
        longPauseQuestion = null
        if (!waits) {
            heldSkip?.settling?.cancel()
            heldSkip = null
        }
        return waits
    }

    /**
     * A seek skip [from] a place the book paused at long ago, where another device may have moved it on since: the
     * skip has landed, and is saved once the server has answered. One made before the server answered a play after the
     * pause takes that answer over, from where the book was when it was asked. Returns whether its save waits: not
     * after a short pause, nor while the server can't be asked or is out of reach, when it saves at once.
     */
    private fun holdSkip(from: PlaybackProgress): Boolean {
        if (heldSkip != null) return true
        if (book.isResuming || requests.waitMillis() == 0L) return false
        longPauseQuestion?.takeIf { it.answer.isActive }?.let { asked ->
            asked.skip = hold(asked.startedFrom, asked.answer)
            return true
        }
        if (!book.isPausedLongAgo(player.clock.nowMillis())) return false
        hold(from, requests.ask(book.id) ?: return false)
        return true
    }

    /** Holds the skip [from] that place, with nothing saved, until the server's [answer] settles it. */
    private fun hold(
        from: PlaybackProgress,
        answer: Deferred<PlaybackProgress?>,
    ): HeldSkip {
        val settling =
            book.scope.launch(start = CoroutineStart.LAZY) {
                try {
                    // an answer called off elsewhere, not this wait, is none: the skip saves where it is
                    answer.join()
                    val server = if (answer.isCancelled) null else answer.await()
                    // another book on its way drops the skip as it loads; if it can't play, the skip settles here
                    player.state.first { !it.isPreparing }
                    settle(from, server)
                } finally {
                    answer.cancel()
                }
            }
        val skip = HeldSkip(from, settling)
        heldSkip = skip
        settling.start()
        return skip
    }

    /**
     * The server's answer to a seek skip [from] a place the book paused at long ago. A newer place from another
     * device has the skip made again from there, as if pressed there, and says so as a late place does; anything else
     * leaves it where it landed. Either way the place is saved now.
     */
    private fun settle(
        from: PlaybackProgress,
        server: PlaybackProgress?,
    ) {
        if (heldSkip?.from !== from) return
        heldSkip = null
        val controller = player.controller ?: return
        if (book.isResuming) return
        val pausedAt = from.currentTimeSeconds
        val skipped = player.bookSeconds() - pausedAt
        val place = LateServerPlace.of(from, server, book.ownSaves, controller.isPlaying, pausedAt)
        place.movesTo()?.let { skipAgainTo(it + skipped) }
        announce(place)
        player.markPlaceUpdated()
        book.restartPause(player.clock.nowMillis())
        saver.save()
    }

    private fun skipAgainTo(seconds: Double) {
        val to = seconds.coerceIn(0.0, book.totalSeconds.takeIf { it > 0 } ?: Double.MAX_VALUE)
        player.moveTo(to)
        Timber.i("Book %s skipped again from another device's newer place, to %d s", book.id, to.toLong())
    }
}
