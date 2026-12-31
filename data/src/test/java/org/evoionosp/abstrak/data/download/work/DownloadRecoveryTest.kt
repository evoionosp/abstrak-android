package org.evoionosp.abstrak.data.download.work

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.evoionosp.abstrak.data.download.file.DownloadFileStore
import org.evoionosp.abstrak.data.library.local.db.AbstrakDatabase
import org.evoionosp.abstrak.data.test.DownloadTestSessions
import org.evoionosp.abstrak.data.test.FakeDownloadWorkScheduler
import org.evoionosp.abstrak.data.test.FakeDownloadWorkScheduler.Scheduled
import org.evoionosp.abstrak.data.test.TestDatabase
import org.evoionosp.abstrak.data.test.downloadTestSession
import org.evoionosp.abstrak.data.test.testTrackDownloadEntity
import org.evoionosp.abstrak.domain.download.model.DownloadStatus
import org.evoionosp.abstrak.domain.server.localnetwork.LocalNetworkAccess
import org.evoionosp.abstrak.domain.session.AccountDataLock
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DownloadRecoveryTest {
    @get:Rule
    val tempDir = TemporaryFolder()
    private lateinit var database: AbstrakDatabase
    private lateinit var recovery: DownloadRecovery
    private val scheduler = FakeDownloadWorkScheduler()
    private val sessions = DownloadTestSessions()
    private val accessGranted = MutableStateFlow(false)
    private val access = mockk<LocalNetworkAccess> { every { granted } returns accessGranted }
    private val offline = MutableStateFlow(false)
    private val dao get() = database.trackDownloadDao()

    @Before
    fun setUp() {
        database = TestDatabase.create()
        recovery = DownloadRecovery(dao, scheduler, sessions, AccountDataLock(), Dispatchers.Unconfined)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `a grant reschedules uncovered work without duplicating pending tracks`() =
        runTest {
            scheduler.pending += Scheduled("book-1", listOf(0), true)
            dao.upsert(testTrackDownloadEntity(wifiOnly = true))
            val part = DownloadFileStore(tempDir.root).tempFile("book-1", 0).apply { parentFile?.mkdirs() }
            part.writeText("legacy audio")
            follow()
            assertTrue(scheduler.scheduled.isEmpty())
            dao.upsert(testTrackDownloadEntity(audiobookId = "book-2"))
            accessGranted.value = true
            assertScheduled(Scheduled("book-2", listOf(0), false))
            assertEquals("legacy audio", part.readText())
        }

    @Test
    fun `queued downloads resume at a sign-in and as offline mode turns off, never before`() =
        runTest {
            sessions.clearSession()
            offline.value = true
            dao.upsert(testTrackDownloadEntity())
            follow()
            sessions.saveSession(downloadTestSession)
            runCurrent()
            assertTrue(scheduler.scheduled.isEmpty())
            offline.value = false
            assertScheduled(Scheduled("book-1", listOf(0), false))
            // work for it is on its way: only what a sign-in finds uncovered is scheduled
            dao.upsert(testTrackDownloadEntity(audiobookId = "book-2"))
            sessions.saveSession(downloadTestSession.copy(signInId = "next-sign-in"))
            assertScheduled(Scheduled("book-1", listOf(0), false), Scheduled("book-2", listOf(0), false))
        }

    @Test
    fun `only the named tracks of a book resume, and none once another account owns the data`() =
        runTest {
            dao.upsertAll(
                listOf(
                    testTrackDownloadEntity(trackIndex = 0),
                    testTrackDownloadEntity(trackIndex = 1),
                    testTrackDownloadEntity(trackIndex = 2, status = DownloadStatus.FAILED),
                ),
            )
            recovery.resumeBook("book-1", "another-account")
            assertTrue(scheduler.scheduled.isEmpty())
            recovery.resumeBook("book-1", downloadTestSession.accountKey, listOf(1, 2))
            assertEquals(listOf(Scheduled("book-1", listOf(1), false)), scheduler.scheduled)
        }

    private fun TestScope.follow() {
        backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) { recovery.follow(access, offline) }
        runCurrent()
    }

    private suspend fun assertScheduled(vararg expected: Scheduled) {
        withTimeout(5_000) { while (scheduler.scheduled.size < expected.size) yield() }
        assertEquals(expected.toList(), scheduler.scheduled)
    }
}
