package org.evoionosp.abstrak.domain.server
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SingleFlightTest {
    private val flights = SingleFlight<String, Int>()
    private var sent = 0

    @Test
    fun `callers asking while a request is on its way get its answer, and send nothing`() =
        runTest {
            val answer = CompletableDeferred<Int>()
            val first = async { flights.run("me") { send(answer) } }
            runCurrent()
            val second = async { flights.run("me") { send(CompletableDeferred(2)) } }
            runCurrent()
            answer.complete(1)
            assertEquals(1, first.await())
            assertEquals(1, second.await())
            assertEquals(1, sent)
        }

    @Test
    fun `other keys, and a later call, send their own`() =
        runTest {
            val answer = CompletableDeferred<Int>()
            val me = async { flights.run("me") { send(answer) } }
            runCurrent()
            assertEquals(2, flights.run("libraries") { send(CompletableDeferred(2)) })
            answer.complete(1)
            me.await()
            assertEquals(3, flights.run("me") { send(CompletableDeferred(3)) })
            assertEquals(3, sent)
        }

    @Test
    fun `when the caller sending it is cancelled, one still waiting sends it`() =
        runTest {
            val first = async { flights.run("me") { send(CompletableDeferred()) } }
            runCurrent()
            val second = async { flights.run("me") { send(CompletableDeferred(2)) } }
            runCurrent()
            first.cancel()
            assertEquals(2, second.await())
            assertEquals(2, sent)
        }

    @Test
    fun `a waiting caller cancelled leaves the request to the one sending it`() =
        runTest {
            val answer = CompletableDeferred<Int>()
            val first = async { flights.run("me") { send(answer) } }
            runCurrent()
            val second = async { flights.run("me") { send(CompletableDeferred(2)) } }
            runCurrent()
            second.cancel()
            runCurrent()
            answer.complete(1)
            assertEquals(1, first.await())
            assertTrue(second.isCancelled)
            assertEquals(1, sent)
        }

    @Test
    fun `a request that fails fails for everyone who waited for it`() =
        runTest {
            val answer = CompletableDeferred<Int>()
            val first = async { runCatching { flights.run("me") { send(answer) } } }
            runCurrent()
            val second = async { runCatching { flights.run("me") { send(CompletableDeferred(2)) } } }
            runCurrent()
            answer.completeExceptionally(IllegalStateException("broken answer"))
            assertTrue(first.await().exceptionOrNull() is IllegalStateException)
            assertTrue(second.await().exceptionOrNull() is IllegalStateException)
            assertEquals(1, sent)
        }

    private suspend fun send(answer: CompletableDeferred<Int>): Int {
        sent++
        return answer.await()
    }
}
