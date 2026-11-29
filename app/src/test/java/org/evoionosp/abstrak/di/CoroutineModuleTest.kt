package org.evoionosp.abstrak.di

import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Test

class CoroutineModuleTest {
    @Test
    fun `work that fails on the application scope is logged instead of crashing, and the scope carries on`() =
        runTest {
            val scope = CoroutineModule.provideApplicationScope(StandardTestDispatcher(testScheduler))
            // unhandled, this would be the app's uncaught exception (and fail the test)
            scope.launch { throw IllegalStateException("a save that went wrong") }
            advanceUntilIdle()
            var ranAfter = false
            scope.launch { ranAfter = true }
            advanceUntilIdle()
            assertTrue(ranAfter)
        }
}
