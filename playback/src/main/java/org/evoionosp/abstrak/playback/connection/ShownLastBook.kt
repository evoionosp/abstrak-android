package org.evoionosp.abstrak.playback.connection

import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.evoionosp.abstrak.domain.audiobook.model.LastBook
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.evoionosp.abstrak.domain.audiobook.repository.LastBookStore
import org.evoionosp.abstrak.domain.audiobook.usecase.ObserveBookProgressUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.RestoreLastBookUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.RestoredBook
import org.evoionosp.abstrak.domain.session.usecase.ObserveSessionUseCase
import org.evoionosp.abstrak.playback.ChapterNavigator
import org.evoionosp.abstrak.playback.NavigableBook
import org.evoionosp.abstrak.playback.PlaybackNotice
import org.evoionosp.abstrak.playback.PlaybackState
import timber.log.Timber

/**
 * The account's last book, brought back at each sign-in and shown paused where the device last had it: nothing is
 * loaded for it until it plays. A place picked meanwhile moves it on the device only.
 */
internal class ShownLastBook(
    private val player: BookPlayer,
    private val chapterNavigator: ChapterNavigator,
    private val restoreLastBook: RestoreLastBookUseCase,
    private val observeBookProgress: ObserveBookProgressUseCase,
    private val observeSession: ObserveSessionUseCase,
    private val lastBookStore: LastBookStore,
    private val tell: (PlaybackNotice) -> Unit,
) {
    /** [place] includes a seek's Finished flag, from before the device has written it down. */
    private class Shown(
        val book: RestoredBook,
        val place: PlaybackProgress,
    )

    /** Kept while another book loads, to go back to if that one can't play. */
    private var shown: Shown? = null

    /** Follows its place, and the catalog in case it goes. */
    private var following: Job? = null

    /** The sign-in whose last book has come back, or is known not to: the startup and a resumption wait for it. */
    private val broughtBackFor = MutableStateFlow<String?>(null)

    /** The book, while it shows with nothing loaded. */
    val showing: RestoredBook? get() = shown?.book?.takeIf { player.state.value.isRestored }

    /** Brings [signInKey]'s last book back from the device alone, unless a book is in the player, or on its way. */
    suspend fun bringBack(signInKey: String) {
        val book = onDevice()
        if (book != null && player.state.value.audiobook == null) {
            show(book)
            Timber.i("Last book %s restored at %d s", book.audiobook.id, book.positionSeconds.toLong())
        }
        broughtBackFor.value = signInKey
    }

    /** Returns once [bringBack] is done for [signInKey], or that sign-in is gone and brings nothing more back. */
    suspend fun awaitBroughtBack(signInKey: String) {
        combine(broughtBackFor, observeSession()) { broughtBack, session ->
            broughtBack == signInKey || session?.signInKey != signInKey
        }.first { it }
    }

    /** The last book as the device has it now, at the place shown when that is newer than the one written down. */
    suspend fun onDevice(): RestoredBook? =
        try {
            restoreLastBook { audiobookId -> shown?.place?.takeIf { showing?.audiobook?.id == audiobookId } }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Restoring the last book failed")
            null
        }

    /** Its place as the device has it, dated when it was recorded. */
    fun placeOf(book: RestoredBook): PlaybackProgress =
        PlaybackProgress(
            currentTimeSeconds = book.positionSeconds,
            durationSeconds = totalSeconds(book).takeIf { it > 0 },
            isFinished = false,
            lastUpdateMillis = book.placeUpdatedAtMillis,
        )

    private fun totalSeconds(book: RestoredBook): Double =
        player.calculator.totalDurationSeconds(book.audiobook, book.detail?.tracks.orEmpty())

    private fun show(
        book: RestoredBook,
        place: PlaybackProgress = placeOf(book),
    ) {
        shown = Shown(book, place)
        player.markPlaceUpdated(book.placeUpdatedAtMillis)
        val tracks = book.detail?.tracks.orEmpty()
        chapterNavigator.use(
            NavigableBook(book.audiobook.id, book.detail?.chapters.orEmpty(), tracks, totalSeconds(book)),
        )
        val at = player.calculator.resolveSeekPosition(book.positionSeconds, tracks)
        // the seek bar shows its track, as for a book the player has
        val track = tracks.getOrNull(at.trackIndex)
        val trackSeconds = track?.durationInSeconds ?: book.audiobook.durationInSeconds ?: 0L
        player.state.update {
            it.copy(
                audiobook = book.audiobook,
                isRestored = true,
                isPlaying = false,
                isPreparing = false,
                isBuffering = false,
                currentPositionMs = if (track == null) (book.positionSeconds * 1000).toLong() else at.offsetMs,
                durationMs = trackSeconds * 1000L,
                currentBookPositionSeconds = book.positionSeconds,
            )
        }
        if (following?.isActive != true) following = player.scope.launch { follow(book) }
    }

    private suspend fun follow(book: RestoredBook) {
        coroutineScope {
            launch { observeBookProgress(book.audiobook.id).filterNotNull().collect(::onRecord) }
            restoreLastBook.awaitGone(book)
            Timber.i("Last book %s is gone from the catalog", book.audiobook.id)
            if (showing != null) {
                shown = null
                chapterNavigator.clear()
                player.state.value = PlaybackState()
            }
            following = null
            coroutineContext.cancelChildren()
        }
    }

    /** A newer place from another device moves it, as it does a paused book in the player. */
    private fun onRecord(record: PlaybackProgress) {
        val book = showing ?: return
        if (record.lastUpdateMillis <= player.placeUpdatedAtMs) return
        val seconds = record.resumeSeconds ?: return
        player.placeUpdatedAtMs = record.lastUpdateMillis
        if (abs(seconds - book.positionSeconds) < SAME_POSITION_SECONDS) return
        show(book.copy(positionSeconds = seconds, placeUpdatedAtMillis = record.lastUpdateMillis), record)
        Timber.i("Book %s moved to the server's place, %d s", book.audiobook.id, seconds.toLong())
        tell(PlaybackNotice.MovedToServerProgress(seconds))
    }

    /** A place picked while it shows: it shows there and the device keeps it; nothing is sent yet. */
    fun seek(seconds: Double) {
        val book = showing ?: return
        val total = totalSeconds(book).takeIf { it > 0 }
        val target = seconds.coerceIn(0.0, total ?: Double.MAX_VALUE)
        val nowMs = player.clock.nowMillis()
        val place = PlaybackProgress(target, total, player.calculator.isFinished(target, total), nowMs)
        show(book.copy(positionSeconds = target, placeUpdatedAtMillis = nowMs), place)
        player.scope.launch { lastBookStore.recordPlace(book.audiobook.id, place) }
    }

    /** Another book is on its way: this one stays to go back to, and stops following its place meanwhile. */
    fun stepAside() {
        following?.cancel()
        following = null
    }

    /** Shows it again after the other book couldn't play; false when there's none to go back to. */
    fun comeBack(): Boolean {
        val last = shown ?: return false
        show(last.book, last.place)
        return true
    }

    /** Whether it's [audiobookId], shown or stepped aside. */
    fun isBook(audiobookId: String): Boolean = shown?.book?.audiobook?.id == audiobookId

    /** A book is in the player, or it stopped: there's no last book to show. */
    fun clear() {
        shown = null
        stepAside()
    }

    /** Stopped by the listener, or gone from the server: [audiobookId] doesn't come back. */
    fun forget(audiobookId: String) {
        if (isBook(audiobookId)) shown = null
        player.scope.launch { lastBookStore.forget(audiobookId) }
    }

    /** [book], which the player has now, is the account's last book, from [startSeconds], a place from [placeDatedAtMs]. */
    suspend fun remember(
        book: LoadedBook,
        startSeconds: Double,
        placeDatedAtMs: Long,
    ) {
        val total = book.totalSeconds.takeIf { it > 0 }
        val isFinished = player.calculator.isFinished(startSeconds, total)
        val place = PlaybackProgress(startSeconds, total, isFinished, placeDatedAtMs)
        lastBookStore.put(LastBook(book.accountKey, book.audiobook.libraryId, book.id, place))
    }

    private companion object {
        const val SAME_POSITION_SECONDS = 1.0
    }
}
