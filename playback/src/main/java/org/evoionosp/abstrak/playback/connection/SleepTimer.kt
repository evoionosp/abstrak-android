package org.evoionosp.abstrak.playback.connection

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.evoionosp.abstrak.domain.time.WallClock
import org.evoionosp.abstrak.playback.PlaybackState
import org.evoionosp.abstrak.playback.SleepTimerState
import org.evoionosp.abstrak.playback.remainingMs
import timber.log.Timber

/** Pauses the book ([onEnd]) once a time is up or a chapter ends. What's set shows in [state]. */
internal class SleepTimer(
    private val scope: CoroutineScope,
    private val clock: WallClock,
    private val state: MutableStateFlow<PlaybackState>,
    private val onEnd: () -> Unit,
) {
    private var countdown: Job? = null

    fun start(minutes: Int) {
        cancel()
        val durationMs = minutes.coerceAtLeast(1) * MILLIS_PER_MINUTE
        show(SleepTimerState.Timer(endsAtMs = clock.nowMillis() + durationMs), remainingMs = durationMs)
        countdown =
            scope.launch {
                delay(durationMs)
                end()
            }
        Timber.i("Sleep timer set: %d minutes", durationMs / MILLIS_PER_MINUTE)
    }

    fun startAtChapterEnd(chapterEndSeconds: Double) {
        cancel()
        show(SleepTimerState.EndOfChapter(chapterEndSeconds))
        Timber.i("Sleep timer set: the end of the chapter, at %d s", chapterEndSeconds.toLong())
    }

    fun cancel() {
        val wasSet = state.value.sleepTimer != SleepTimerState.Off
        turnOff()
        if (wasSet) Timber.i("Sleep timer cancelled")
    }

    /** The player stopped, and what was set goes with it. */
    fun clear() = turnOff()

    /** The time left, at [nowMs]; null with no time set. */
    fun remainingMs(nowMs: Long): Long? = state.value.sleepTimer.remainingMs(nowMs)

    /** The book is at [bookSeconds] at [nowMs]. */
    fun onTick(
        bookSeconds: Double,
        nowMs: Long,
    ) {
        val isUp =
            when (val timer = state.value.sleepTimer) {
                is SleepTimerState.Timer -> nowMs >= timer.endsAtMs
                is SleepTimerState.EndOfChapter -> bookSeconds >= timer.targetBookSeconds
                SleepTimerState.Off -> false
            }
        if (isUp) end()
    }

    private fun end() {
        if (state.value.sleepTimer == SleepTimerState.Off) return
        turnOff()
        Timber.i("Sleep timer ended: pausing")
        onEnd()
    }

    private fun turnOff() {
        countdown?.cancel()
        countdown = null
        show(SleepTimerState.Off)
    }

    private fun show(
        timer: SleepTimerState,
        remainingMs: Long? = null,
    ) = state.update { it.copy(sleepTimer = timer, sleepRemainingMs = remainingMs) }

    private companion object {
        const val MILLIS_PER_MINUTE = 60_000L
    }
}
