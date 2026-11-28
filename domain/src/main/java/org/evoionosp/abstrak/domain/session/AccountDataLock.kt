package org.evoionosp.abstrak.domain.session

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * One lock for the device's own writes of where books are, and for the wipe of an account's data:
 * a progress save's Continue Listening update and queued row, a sync settling a queued row (taking
 * the server's place, or dropping a book the server turned down for good), and clearing the catalog.
 *
 * A write checks inside it that its session still speaks for the signed-in account, so it lands
 * before a wipe or not at all, and never in the next account's data. Two writes of one book can't
 * interleave, so the shelf and the queue always tell the same story. Hold it only around local
 * writes, never across a network call.
 */
@Singleton
class AccountDataLock
    @Inject
    constructor() {
        private val mutex = Mutex()

        suspend fun <T> withLock(block: suspend () -> T): T = mutex.withLock { block() }
    }
