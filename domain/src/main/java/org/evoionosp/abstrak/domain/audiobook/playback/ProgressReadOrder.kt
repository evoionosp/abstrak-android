package org.evoionosp.abstrak.domain.audiobook.playback

import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Orders progress-save reads in this process, so a stale save is dropped whatever the wall clock does.
 * The wall clock only dates each save for the server (lastUpdate).
 */
@Singleton
class ProgressReadOrder
    @Inject
    constructor() {
        private val last = AtomicLong()

        fun next(): Long = last.incrementAndGet()
    }
