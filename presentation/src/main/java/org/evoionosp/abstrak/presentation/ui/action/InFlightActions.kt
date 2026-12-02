package org.evoionosp.abstrak.presentation.ui.action

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Runs a screen's one-shot actions (a sign-in, a delete, a place change) once at a time each: an action asked for
 * again while it runs is ignored, so a second tap, or a tap while the device or the network is slow, does nothing.
 * The action's key is taken before its work starts, so a second call in the same frame is ignored too.
 */
class InFlightActions<K : Any>(
    private val scope: CoroutineScope,
) {
    private val keys = MutableStateFlow<Set<K>>(emptySet())

    /** The keys at work, for the screen to disable their buttons or show their progress. */
    val running: StateFlow<Set<K>> = keys.asStateFlow()

    /**
     * Runs [block] in the scope for [key], unless [key] is at work: then it returns false and nothing runs.
     * [settleMillis] holds the key that much longer after the work, for a button that turns into its opposite
     * under the finger.
     */
    fun launch(
        key: K,
        settleMillis: Long = 0L,
        block: suspend CoroutineScope.() -> Unit,
    ): Boolean {
        if (!take(key)) return false
        scope
            .launch {
                block()
                delay(settleMillis)
            }.invokeOnCompletion { release(key) }
        return true
    }

    /**
     * As [launch], for work that runs in another scope, such as the app's, to outlive the screen: [start] starts it
     * and returns its job, and [key] stays taken until that job is done.
     */
    fun track(
        key: K,
        settleMillis: Long = 0L,
        start: () -> Job,
    ): Boolean {
        if (!take(key)) return false
        val work =
            try {
                start()
            } catch (e: Throwable) {
                release(key)
                throw e
            }
        scope
            .launch {
                work.join()
                delay(settleMillis)
            }.invokeOnCompletion { release(key) }
        return true
    }

    private fun take(key: K): Boolean = key !in keys.getAndUpdate { it + key }

    private fun release(key: K) = keys.update { it - key }

    companion object {
        /** How long a button that turned into its opposite ignores taps after its action: longer than a double tap. */
        const val SETTLE_MILLIS = 500L
    }
}
