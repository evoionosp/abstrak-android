package org.evoionosp.abstrak.domain.stats.usecase

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.domain.session.AccountDataLock
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.stats.model.Heard
import org.evoionosp.abstrak.domain.stats.model.Heard.Then
import org.evoionosp.abstrak.domain.testing.FakeListeningSessionStore
import org.evoionosp.abstrak.domain.testing.FakeListeningSyncScheduler
import org.evoionosp.abstrak.domain.testing.FakeSessionStore
import org.junit.Assert.assertEquals
import org.junit.Test

class RecordListeningUseCaseTest {
    private val signedIn = LoginSession("access-1", "refresh-1", "user-1", "demo", "https://example.com")
    private val sessions = FakeSessionStore(signedIn)
    private val store = FakeListeningSessionStore()
    private val scheduler = FakeListeningSyncScheduler()
    private val zone = ZoneId.of("America/Los_Angeles")
    private val record = RecordListeningUseCase(store, scheduler, sessions, AccountDataLock()) { zone }
    private var nowMillis = millis(LocalDateTime.of(2026, 12, 29, 21, 0))
    private var place = 100.0

    @Test
    fun `listening through short pauses is one session, sent once a pause has lasted`() =
        runTest {
            listen(seconds = 15)
            listen(seconds = 10, then = Then.PAUSED)
            assertEquals(1, scheduler.scheduledAfterPause)
            nowMillis += RecordListeningUseCase.PAUSE_MILLIS - 60_000L
            listen(seconds = 30, then = Then.PAUSED)
            val session = store.getAll().single()
            assertEquals(55_000L, session.listenedMillis)
            assertEquals(LocalDate.of(2026, 12, 29), session.date)
            assertEquals(listOf(100.0, 155.0), listOf(session.startSeconds, session.currentSeconds))
            assertEquals(nowMillis, session.updatedAtMillis)
            assertEquals(0, scheduler.scheduled)
            assertEquals(emptyList<Any>(), record.ended(nowMillis + RecordListeningUseCase.PAUSE_MILLIS - 1))
            assertEquals(listOf(session), record.ended(nowMillis + RecordListeningUseCase.PAUSE_MILLIS))
        }

    @Test
    fun `a session ends with a long pause, its book, its day, or an hour of listening`() =
        runTest {
            listen(seconds = 20)
            nowMillis += RecordListeningUseCase.PAUSE_MILLIS
            listen(seconds = 20)
            assertEquals(1, scheduler.scheduled)
            listen(seconds = 20, book = "book-2")
            assertEquals(2, scheduler.scheduled)
            nowMillis = millis(LocalDateTime.of(2026, 12, 30, 0, 0)) - 1_000L
            listen(seconds = 20, book = "book-2")
            assertEquals(3, scheduler.scheduled)
            nowMillis = millis(LocalDateTime.of(2026, 12, 30, 0, 1))
            listen(seconds = 3_600, book = "book-2")
            listen(seconds = 20, book = "book-2")
            assertEquals(4, scheduler.scheduled)
            assertEquals(listOf(20L, 20L, 20L, 3_620L, 20L), store.getAll().map { it.listenedMillis / 1_000 })
            assertEquals(4, record.ended(nowMillis).size)
        }

    @Test
    fun `the book leaving the player ends the session, whatever was left of it`() =
        runTest {
            listen(seconds = 20)
            listen(seconds = 0, then = Then.ENDED)
            assertEquals(1, scheduler.scheduled)
            assertEquals(1, record.ended(nowMillis).size)
            listen(seconds = 20)
            assertEquals(2, store.getAll().size)
        }

    @Test
    fun `a few seconds count for nothing, and are never kept`() =
        runTest {
            listen(seconds = 14, then = Then.PAUSED)
            listen(seconds = 0, then = Then.ENDED)
            assertEquals(emptyList<Any>(), store.getAll())
            assertEquals(0, scheduler.scheduled + scheduler.scheduledAfterPause)
        }

    @Test
    fun `an expired session keeps the listening, another account's data turns it away`() =
        runTest {
            sessions.clearSession()
            listen(seconds = 20)
            assertEquals(1, store.getAll().size)
            sessions.saveSession(signedIn.copy(userId = "user-2"))
            listen(seconds = 20)
            assertEquals(20_000L, store.getAll().single().listenedMillis)
        }

    @Test
    fun `signing out ends the session going on`() =
        runTest {
            listen(seconds = 20)
            assertEquals(emptyList<Any>(), record.ended(nowMillis))
            assertEquals(1, record.ended(nowMillis, endCurrent = true).size)
            listen(seconds = 20)
            assertEquals(2, store.getAll().size)
        }

    @Test
    fun `a clock set back ends the session, rather than leaving it waiting`() =
        runTest {
            listen(seconds = 20)
            nowMillis -= 3_600_000L
            listen(seconds = 20)
            assertEquals(2, store.getAll().size)
            assertEquals(1, scheduler.scheduled)
        }

    private suspend fun listen(
        seconds: Int,
        then: Then = Then.PLAYING,
        book: String = "book-1",
    ) {
        val from = place
        place += seconds
        nowMillis += seconds * 1_000L
        record(Heard(signedIn.accountKey, "lib-1", book, seconds * 1_000L, from, place, nowMillis, then))
    }

    private fun millis(at: LocalDateTime) = at.atZone(zone).toInstant().toEpochMilli()
}
