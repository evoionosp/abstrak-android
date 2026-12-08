package org.evoionosp.abstrak.presentation.bookdetails
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BookDetailsOpenerTest {
    private val dispatcher = StandardTestDispatcher()
    private val book = Audiobook("book-1", "lib-1", "Dune", "Frank Herbert", "", null, 300L)
    private val readiness = mockk<BookDetailsReadiness>()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /** The books whose page opened, as the app shell hears them. */
    private fun TestScope.opened(opener: BookDetailsOpener): MutableList<Audiobook> {
        val books = mutableListOf<Audiobook>()
        backgroundScope.launch { opener.ready.collect { books += it } }
        runCurrent()
        return books
    }

    @Test
    fun `a book's page opens once the device has answered for it`() =
        runTest(dispatcher) {
            val answer = CompletableDeferred<Unit>()
            coEvery { readiness.prepare(book, 840) } coAnswers { answer.await() }
            val opener = BookDetailsOpener(readiness)
            val opened = opened(opener)
            opener.open(book, coverPx = 840)
            advanceTimeBy(BOOK_OPEN_BUDGET_MILLIS / 2)
            assertTrue(opened.isEmpty())
            answer.complete(Unit)
            runCurrent()
            assertEquals(listOf(book), opened)
        }

    @Test
    fun `on a slow device the page opens at the budget, on what was read by then`() =
        runTest(dispatcher) {
            coEvery { readiness.prepare(any(), any()) } coAnswers { awaitCancellation() }
            val opener = BookDetailsOpener(readiness)
            val opened = opened(opener)
            opener.open(book, coverPx = 840)
            advanceTimeBy(BOOK_OPEN_BUDGET_MILLIS - 1)
            runCurrent()
            assertTrue(opened.isEmpty())
            advanceTimeBy(2)
            runCurrent()
            assertEquals(listOf(book), opened)
        }

    @Test
    fun `a tap while a book opens does nothing`() =
        runTest(dispatcher) {
            val answer = CompletableDeferred<Unit>()
            coEvery { readiness.prepare(any(), any()) } coAnswers { answer.await() }
            val opener = BookDetailsOpener(readiness)
            val opened = opened(opener)
            val other = book.copy(id = "book-2")
            opener.open(book, coverPx = 840)
            opener.open(other, coverPx = 840)
            answer.complete(Unit)
            advanceUntilIdle()
            runCurrent()
            assertEquals(listOf(book), opened)
            coVerify(exactly = 0) { readiness.prepare(other, any()) }
            // once it's open, the next tap opens the next book
            opener.open(other, coverPx = 840)
            advanceUntilIdle()
            runCurrent()
            assertEquals(listOf(book, other), opened)
        }

    @Test
    fun `a read of the device that fails still opens the page, which reads it again itself`() =
        runTest(dispatcher) {
            coEvery { readiness.prepare(any(), any()) } throws IllegalStateException("broken database")
            val opener = BookDetailsOpener(readiness)
            val opened = opened(opener)
            opener.open(book, coverPx = 840)
            advanceUntilIdle()
            runCurrent()
            assertEquals(listOf(book), opened)
        }
}
