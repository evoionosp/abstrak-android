package org.evoionosp.abstrak.playback
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Loads that keep failing while a book plays on from what it has are told once a stretch, after 10 s of it. */
@OptIn(ExperimentalCoroutinesApi::class)
class StreamHealthTest {
    @Test
    fun `a book loaded hasn't played until it plays`() =
        runTest {
            val health = StreamHealth(backgroundScope) { currentTime }
            health.onPlaying()
            health.onBookLoaded()
            assertFalse(health.hasPlayed)
            health.onPlaying()
            assertTrue(health.hasPlayed)
        }

    @Test
    fun `loads failing for 10 s while the book plays on are told once, and not before`() =
        runTest {
            val (health, told) = playing()
            health.onLoadFailed(loadStartedAtMillis = currentTime)
            advanceTimeBy(3_000L)
            health.onLoadFailed(loadStartedAtMillis = currentTime)
            advanceTimeBy(6_900L)
            assertEquals(0, told.size)
            advanceTimeBy(200L)
            assertEquals(1, told.size)
            health.onLoadFailed(loadStartedAtMillis = currentTime)
            advanceTimeBy(30_000L)
            assertEquals("once a stretch", 1, told.size)
        }

    @Test
    fun `a load that hung for 10 s before it failed is told at once`() =
        runTest {
            val (health, told) = playing()
            advanceTimeBy(10_000L)
            health.onLoadFailed(loadStartedAtMillis = currentTime - 10_000L)
            runCurrent()
            assertEquals(1, told.size)
        }

    @Test
    fun `a stream that gives again ends the stretch, and the next one is told again`() =
        runTest {
            val (health, told) = playing()
            health.onLoadFailed(loadStartedAtMillis = currentTime)
            advanceTimeBy(5_000L)
            health.endStretch()
            advanceTimeBy(10_000L)
            assertEquals(0, told.size)
            health.onLoadFailed(loadStartedAtMillis = currentTime)
            advanceTimeBy(10_100L)
            assertEquals(1, told.size)
            health.endStretch()
            health.onLoadFailed(loadStartedAtMillis = currentTime)
            advanceTimeBy(10_100L)
            assertEquals(2, told.size)
        }

    @Test
    fun `a failure long after the last starts a stretch of its own, told again`() =
        runTest {
            val (health, told) = playing()
            health.onLoadFailed(loadStartedAtMillis = currentTime)
            advanceTimeBy(10_100L)
            assertEquals(1, told.size)
            advanceTimeBy(60_000L)
            // the stream ran in between, though nothing said so: this failure is the first of a new stretch
            health.onLoadFailed(loadStartedAtMillis = currentTime)
            advanceTimeBy(9_000L)
            assertEquals(1, told.size)
            advanceTimeBy(1_100L)
            assertEquals(2, told.size)
        }

    @Test
    fun `before the book has played, failed loads tell nothing, as the book couldn't start`() =
        runTest {
            val health = StreamHealth(backgroundScope) { currentTime }
            val told = mutableListOf<Unit>()
            health.troubled.onEach { told += it }.launchIn(backgroundScope)
            health.onBookLoaded()
            health.onLoadFailed(loadStartedAtMillis = currentTime - 20_000L)
            advanceTimeBy(30_000L)
            assertEquals(0, told.size)
        }

    /** A book playing, and what [StreamHealth] tells of its stream. */
    private fun TestScope.playing(): Pair<StreamHealth, MutableList<Unit>> {
        val health = StreamHealth(backgroundScope) { currentTime }
        val told = mutableListOf<Unit>()
        health.troubled.onEach { told += it }.launchIn(backgroundScope)
        health.onBookLoaded()
        health.onPlaying()
        runCurrent()
        return health to told
    }
}
