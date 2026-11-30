package org.evoionosp.abstrak.domain.session

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Guards local writes of where books are, and an account's data wipe; a write checks its session inside it.
 * Hold it only around local writes, never across a network call.
 */
@Singleton
class AccountDataLock
    @Inject
    constructor() {
        private val mutex = Mutex()

        suspend fun <T> withLock(block: suspend () -> T): T = mutex.withLock { block() }
    }
