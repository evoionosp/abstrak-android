package org.evoionosp.abstrak.presentation.ui.action

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class InFlightActionsTest {
    private val failures = mutableListOf<Throwable>()

    private fun TestScope.actions(): Pair<InFlightActions<String>, CoroutineScope> {
        val scope =
            CoroutineScope(
                SupervisorJob() + StandardTestDispatcher(testScheduler) + CoroutineExceptionHandler { _, e -> failures += e },
            )
        return InFlightActions<String>(scope) to scope
    }

    @Test
    fun `an action asked for again while it runs is ignored, and its work runs once`() =
        runTest {
            val (actions, _) = actions()
            val gate = CompletableDeferred<Unit>()
            var runs = 0
            assertTrue(
                actions.launch("delete") {
                    runs++
                    gate.await()
                },
            )
            runCurrent()
            assertFalse(actions.launch("delete") { runs++ })
            gate.complete(Unit)
            advanceUntilIdle()
            assertEquals(1, runs)
        }

    @Test
    fun `the key is taken before the work starts, so a second call in the same frame is ignored`() =
        runTest {
            val (actions, _) = actions()
            var runs = 0
            // nothing has run yet when the second tap comes in
            assertTrue(actions.launch("sign in") { runs++ })
            assertFalse(actions.launch("sign in") { runs++ })
            advanceUntilIdle()
            assertEquals(1, runs)
        }

    @Test
    fun `once its work is done, the action can run again`() =
        runTest {
            val (actions, _) = actions()
            var runs = 0
            actions.launch("retry") { runs++ }
            advanceUntilIdle()
            assertTrue(actions.launch("retry") { runs++ })
            advanceUntilIdle()
            assertEquals(2, runs)
        }

    @Test
    fun `different actions run side by side`() =
        runTest {
            val (actions, _) = actions()
            val gate = CompletableDeferred<Unit>()
            assertTrue(actions.launch("chapter 1") { gate.await() })
            assertTrue(actions.launch("chapter 2") { gate.await() })
            runCurrent()
            assertEquals(setOf("chapter 1", "chapter 2"), actions.running.value)
            gate.complete(Unit)
            advanceUntilIdle()
            assertEquals(emptySet<String>(), actions.running.value)
        }

    @Test
    fun `running holds an action's key from the call until its work is done`() =
        runTest {
            val (actions, _) = actions()
            val gate = CompletableDeferred<Unit>()
            actions.launch("log out") { gate.await() }
            assertEquals(setOf("log out"), actions.running.value)
            runCurrent()
            assertEquals(setOf("log out"), actions.running.value)
            gate.complete(Unit)
            advanceUntilIdle()
            assertEquals(emptySet<String>(), actions.running.value)
        }

    @Test
    fun `an action whose work fails frees its key`() =
        runTest {
            val (actions, _) = actions()
            actions.launch("delete") { error("disk full") }
            advanceUntilIdle()
            assertEquals(1, failures.size)
            assertEquals(emptySet<String>(), actions.running.value)
            assertTrue(actions.launch("delete") { })
        }

    @Test
    fun `a screen that goes away frees its keys`() =
        runTest {
            val (actions, scope) = actions()
            actions.launch("delete") { CompletableDeferred<Unit>().await() }
            runCurrent()
            scope.cancel()
            runCurrent()
            assertEquals(emptySet<String>(), actions.running.value)
        }

    @Test
    fun `a settle holds the key that much longer after the work`() =
        runTest {
            val (actions, _) = actions()
            actions.launch("download", settleMillis = 500L) { }
            runCurrent()
            advanceTimeBy(499L)
            assertFalse(actions.launch("download") { })
            advanceTimeBy(2L)
            assertEquals(emptySet<String>(), actions.running.value)
            assertTrue(actions.launch("download") { })
        }

    @Test
    fun `work tracked in another scope holds the key until it's done, and outlives the screen`() =
        runTest {
            val (actions, scope) = actions()
            val work = Job()
            var starts = 0
            assertTrue(
                actions.track("mark finished") {
                    starts++
                    work
                },
            )
            assertFalse(
                actions.track("mark finished") {
                    starts++
                    Job()
                },
            )
            runCurrent()
            assertEquals(setOf("mark finished"), actions.running.value)
            work.complete()
            advanceUntilIdle()
            assertEquals(emptySet<String>(), actions.running.value)
            assertEquals(1, starts)
            val longWork = Job()
            actions.track("mark finished") { longWork }
            scope.cancel()
            runCurrent()
            assertTrue(longWork.isActive)
            assertEquals(emptySet<String>(), actions.running.value)
        }

    @Test
    fun `tracked work that can't start frees its key`() =
        runTest {
            val (actions, _) = actions()
            val failed = runCatching { actions.track("mark finished") { error("no session") } }
            assertTrue(failed.isFailure)
            assertEquals(emptySet<String>(), actions.running.value)
        }
}
