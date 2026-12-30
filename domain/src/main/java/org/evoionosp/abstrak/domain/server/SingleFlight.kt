package org.evoionosp.abstrak.domain.server
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * One request per key at a time: a caller that finds the key's request on its way waits for it and gets its answer,
 * instead of sending it again. When the caller that sent it is cancelled, one still waiting sends it.
 */
class SingleFlight<K : Any, V> {
    private val lock = Mutex()
    private val running = HashMap<K, CompletableDeferred<V>>()

    suspend fun run(
        key: K,
        block: suspend () -> V,
    ): V {
        while (true) {
            val (flight, sends) =
                lock.withLock {
                    running[key]?.let { onItsWay -> onItsWay to false }
                        ?: CompletableDeferred<V>().also { running[key] = it }.let { sent -> sent to true }
                }
            if (!sends) {
                try {
                    return flight.await()
                } catch (e: CancellationException) {
                    // this caller cancelled: it goes; the one sending it cancelled: this one sends it
                    currentCoroutineContext().ensureActive()
                    continue
                }
            }
            val answer =
                try {
                    block()
                } catch (e: Throwable) {
                    settle(key, flight) { completeExceptionally(e) }
                    throw e
                }
            settle(key, flight) { complete(answer) }
            return answer
        }
    }

    private suspend fun settle(
        key: K,
        flight: CompletableDeferred<V>,
        outcome: CompletableDeferred<V>.() -> Unit,
    ) {
        withContext(NonCancellable) { lock.withLock { if (running[key] === flight) running.remove(key) } }
        flight.outcome()
    }
}
