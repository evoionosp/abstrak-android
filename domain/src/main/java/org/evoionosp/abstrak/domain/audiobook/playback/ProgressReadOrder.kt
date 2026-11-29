package org.evoionosp.abstrak.domain.audiobook.playback

import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Numbers the moments where a book is read for a progress save, in the order they happen in this
 * process. A save read before the newest one already made for its book is stale, and dropped
 * ([org.evoionosp.abstrak.domain.audiobook.usecase.SavePlaybackProgressUseCase]): this order tells
 * which came first whatever the wall clock does, so setting a fast clock back doesn't make every
 * save look older than the last. The wall clock still dates each save for the server (lastUpdate).
 */
@Singleton
class ProgressReadOrder
    @Inject
    constructor() {
        private val last = AtomicLong()

        /** The next read's number, higher than every one handed out before it. */
        fun next(): Long = last.incrementAndGet()
    }
