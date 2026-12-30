package org.evoionosp.abstrak.data.work
import android.content.Context
import android.util.Log
import androidx.concurrent.futures.CallbackToFutureAdapter
import androidx.test.core.app.ApplicationProvider
import androidx.work.Data
import androidx.work.ForegroundInfo
import androidx.work.ForegroundUpdater
import androidx.work.ListenableWorker
import androidx.work.ProgressUpdater
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.hilt.android.EntryPointAccessors
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.evoionosp.abstrak.data.audiobook.local.entity.AudiobookDetailEntity
import org.evoionosp.abstrak.data.audiobook.local.entity.AudiobookTrackEntity
import org.evoionosp.abstrak.data.audiobook.sync.ProgressSyncWorker
import org.evoionosp.abstrak.data.audiobook.sync.ProgressSyncWorkerEntryPoint
import org.evoionosp.abstrak.data.bookmark.sync.BookmarkSyncWorker
import org.evoionosp.abstrak.data.bookmark.sync.BookmarkSyncWorkerEntryPoint
import org.evoionosp.abstrak.data.download.file.DownloadFileStore
import org.evoionosp.abstrak.data.download.remote.RemoteFileDownloader
import org.evoionosp.abstrak.data.download.repository.DownloadRepositoryImpl
import org.evoionosp.abstrak.data.download.work.BatchResult
import org.evoionosp.abstrak.data.download.work.DownloadBookLocks
import org.evoionosp.abstrak.data.download.work.DownloadWorkerEntryPoint
import org.evoionosp.abstrak.data.download.work.TrackBatchDownloader
import org.evoionosp.abstrak.data.download.work.TrackDownloadWorker
import org.evoionosp.abstrak.data.storage.StorageMeter
import org.evoionosp.abstrak.data.test.CapturingTree
import org.evoionosp.abstrak.data.test.DownloadTestSessions
import org.evoionosp.abstrak.data.test.FakeDownloadWorkScheduler
import org.evoionosp.abstrak.data.test.TestDatabase
import org.evoionosp.abstrak.data.test.downloadTestSession
import org.evoionosp.abstrak.data.test.testTrackDownloadEntity
import org.evoionosp.abstrak.domain.audiobook.model.PendingProgress
import org.evoionosp.abstrak.domain.audiobook.repository.PendingProgressStore
import org.evoionosp.abstrak.domain.audiobook.usecase.ProgressSyncResult
import org.evoionosp.abstrak.domain.audiobook.usecase.SyncPendingProgressUseCase
import org.evoionosp.abstrak.domain.bookmark.usecase.SyncBookmarksUseCase
import org.evoionosp.abstrak.domain.download.model.DownloadStatus
import org.evoionosp.abstrak.domain.server.localnetwork.LocalNetworkAccess
import org.evoionosp.abstrak.domain.session.AccountDataLock
import org.evoionosp.abstrak.domain.session.usecase.GetValidSessionUseCase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import timber.log.Timber

/** What WorkManager would catch and log only to logcat reaches the diagnostics file, with the attempt. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WorkerLoggingTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val logged = CapturingTree()

    @get:Rule
    val temporaryFiles = TemporaryFolder()

    @Before
    fun setUp() {
        Timber.plant(logged)
        mockkStatic(EntryPointAccessors::class)
    }

    @After
    fun tearDown() {
        unmockkStatic(EntryPointAccessors::class)
        Timber.uproot(logged)
    }

    private fun params(
        attemptsBefore: Int,
        signInKey: String? = null,
        accountKey: String? = null,
        wifiOnly: Boolean = false,
        tracks: List<Int> = listOf(0, 1),
        foreground: MutableList<ForegroundInfo> = mutableListOf(),
    ) = mockk<WorkerParameters>(relaxed = true) {
        every { runAttemptCount } returns attemptsBefore
        every { foregroundUpdater } returns
            ForegroundUpdater { _, _, info ->
                foreground += info
                completedUpdate()
            }
        every { progressUpdater } returns ProgressUpdater { _, _, _ -> completedUpdate() }
        every { inputData } returns
            Data
                .Builder()
                .putAll(workDataOf(TrackDownloadWorker.KEY_BOOK to "li_1", TrackDownloadWorker.KEY_TRACKS to tracks.toIntArray()))
                .putBoolean(TrackDownloadWorker.KEY_WIFI_ONLY, wifiOnly)
                .apply {
                    if (signInKey != null) putString("signInKey", signInKey)
                    if (accountKey != null) putString("downloadAccount", accountKey)
                }.build()
    }

    private fun completedUpdate() =
        CallbackToFutureAdapter.getFuture<Void> { completion ->
            completion.set(null)
            Unit
        }

    private inline fun <reified T : Any> entryPoint(entryPoint: T) {
        every { EntryPointAccessors.fromApplication(any(), T::class.java) } returns entryPoint
    }

    private fun assertLoggedUnexpected(
        worker: String,
        attempt: Int,
        error: Throwable,
    ) {
        val warning = logged.entries.single { it.priority == Log.WARN }
        assertEquals("$worker failed unexpectedly on attempt $attempt", warning.message.lines().first())
        assertSame(error, warning.throwable)
    }

    @Test
    fun `progress sync that throws fails the run and logs the attempt`() =
        runTest {
            val error = IllegalStateException("database closed")
            entryPoint(
                mockk<ProgressSyncWorkerEntryPoint> {
                    every { pendingProgressStore() } returns mockk { coEvery { getAll() } throws error }
                    every { syncPendingProgress() } returns mockk()
                },
            )
            val result = ProgressSyncWorker(context, params(attemptsBefore = 2)).doWork()
            assertEquals(ListenableWorker.Result.failure(), result)
            assertLoggedUnexpected("ProgressSyncWorker", attempt = 3, error)
        }

    @Test
    fun `progress sync leaves a breadcrumb of what it sent and what is still queued`() =
        runTest {
            val queue = mockk<PendingProgressStore>()
            val pending = mockk<PendingProgress>()
            coEvery { queue.getAll() } returnsMany listOf(listOf(pending, pending, pending), listOf(pending))
            val sync = mockk<SyncPendingProgressUseCase> { coEvery { this@mockk.invoke(null) } returns ProgressSyncResult.RETRY }
            entryPoint(
                mockk<ProgressSyncWorkerEntryPoint> {
                    every { pendingProgressStore() } returns queue
                    every { syncPendingProgress() } returns sync
                    every { pendingProgressDao() } returns mockk { every { count() } returns 1 }
                    every { ioDispatcher() } returns StandardTestDispatcher(testScheduler)
                },
            )
            assertEquals(ListenableWorker.Result.retry(), ProgressSyncWorker(context, params(attemptsBefore = 0)).doWork())
            val breadcrumb = logged.entries.single()
            assertEquals(Log.INFO, breadcrumb.priority)
            assertEquals("Progress sync RETRY on attempt 1: 2 sent or settled, 1 still queued", breadcrumb.message)
        }

    @Test
    fun `progress queued after the sync's last check makes the worker retry`() =
        runTest {
            val queue = mockk<PendingProgressStore>()
            val pending = mockk<PendingProgress>()
            coEvery { queue.getAll() } returnsMany listOf(emptyList(), listOf(pending))
            val sync = mockk<SyncPendingProgressUseCase> { coEvery { this@mockk.invoke(null) } returns ProgressSyncResult.DONE }
            entryPoint(
                mockk<ProgressSyncWorkerEntryPoint> {
                    every { pendingProgressStore() } returns queue
                    every { syncPendingProgress() } returns sync
                    every { pendingProgressDao() } returns mockk { every { count() } returns 1 }
                    every { ioDispatcher() } returns StandardTestDispatcher(testScheduler)
                },
            )
            assertEquals(ListenableWorker.Result.retry(), ProgressSyncWorker(context, params(attemptsBefore = 0)).doWork())
        }

    @Test
    fun `bookmark sync that throws fails the run and logs the attempt`() =
        runTest {
            val error = IllegalStateException("no such table")
            entryPoint(
                mockk<BookmarkSyncWorkerEntryPoint> {
                    every { syncBookmarks() } returns mockk<SyncBookmarksUseCase> { coEvery { this@mockk.invoke(false) } throws error }
                },
            )
            val result = BookmarkSyncWorker(context, params(attemptsBefore = 4)).doWork()
            assertEquals(ListenableWorker.Result.failure(), result)
            assertLoggedUnexpected("BookmarkSyncWorker", attempt = 5, error)
        }

    @Test
    fun `download work continues under the current session after a same-account sign-in`() =
        runTest {
            val sessions = DownloadTestSessions()
            val next = downloadTestSession.copy(accessToken = "new-access", signInId = "new-sign-in")
            sessions.saveSession(next)
            val validSession = mockk<GetValidSessionUseCase> { coEvery { this@mockk.invoke() } returns sessions.session.value }
            var token: String? = null
            entryPoint(
                mockk<DownloadWorkerEntryPoint> {
                    every { offlineModeState() } returns mockk { every { isEnabled } returns flowOf(false) }
                    every { sessionStore() } returns sessions
                    every { getValidSession() } returns validSession
                    every { batchDownloader() } returns
                        mockk {
                            coEvery { downloadBatch(any(), any(), any(), any(), any(), any(), any()) } coAnswers {
                                token = arg<suspend () -> String?>(2).invoke()
                                BatchResult(retryNeeded = false, aborted = false)
                            }
                        }
                },
            )
            val worker = TrackDownloadWorker(context, params(attemptsBefore = 0, accountKey = downloadTestSession.accountKey))
            assertEquals(ListenableWorker.Result.success(), worker.doWork())
            assertEquals(next.accessToken, token)
        }

    @Test
    fun `a running Wi-Fi worker hands its remaining tracks to the connected chain when relaxed`() =
        runTest {
            val database = TestDatabase.create()
            try {
                val sessions = DownloadTestSessions()
                val account = downloadTestSession.accountKey
                val dao = database.trackDownloadDao()
                val details = database.audiobookDetailDao()
                val locks = AccountDataLock()
                val files = temporaryFiles.newFolder()
                val store = DownloadFileStore(files)
                val scheduler = FakeDownloadWorkScheduler()
                val repository =
                    DownloadRepositoryImpl(
                        dao,
                        details,
                        store,
                        StorageMeter(temporaryFiles.newFolder(), files),
                        scheduler,
                        sessions,
                        locks,
                        Dispatchers.Unconfined,
                        backgroundScope,
                    )
                val requests = mutableListOf<String>()
                val client =
                    OkHttpClient
                        .Builder()
                        .addInterceptor { chain ->
                            val request = chain.request()
                            requests += request.url.encodedPath
                            Response
                                .Builder()
                                .request(request)
                                .protocol(Protocol.HTTP_1_1)
                                .code(200)
                                .message("OK")
                                .body("audio".toResponseBody())
                                .build()
                        }.build()
                val batcher =
                    TrackBatchDownloader(
                        dao,
                        details,
                        store,
                        RemoteFileDownloader(client, Dispatchers.Unconfined),
                        DownloadBookLocks(),
                        locks,
                        Dispatchers.Unconfined,
                    )
                details.upsertDetail(AudiobookDetailEntity("li_1", "lib", "Book", "", "", null, 100L, null, 0L))
                details.upsertTracks(
                    (0..2).map { AudiobookTrackEntity("li_1", it, 0L, 100L, "Track", "https://example.com/file/$it", "audio/mpeg") },
                )
                val firstTrackClaimed = CompletableDeferred<Unit>()
                val allowTransfer = CompletableDeferred<Unit>()
                val validSession = mockk<GetValidSessionUseCase>()
                coEvery { validSession() } coAnswers {
                    firstTrackClaimed.complete(Unit)
                    allowTransfer.await()
                    sessions.session.value
                }
                entryPoint(
                    mockk<DownloadWorkerEntryPoint> {
                        every { offlineModeState() } returns mockk { every { isEnabled } returns flowOf(false) }
                        every { sessionStore() } returns sessions
                        every { getValidSession() } returns validSession
                        every { batchDownloader() } returns batcher
                    },
                )
                repository.enqueueTracks("li_1", listOf(0, 1), wifiOnly = true)
                val wifi = async { TrackDownloadWorker(context, params(0, accountKey = account, wifiOnly = true)).doWork() }
                firstTrackClaimed.await()
                repository.enqueueTracks("li_1", listOf(2), wifiOnly = false)
                allowTransfer.complete(Unit)
                assertEquals(ListenableWorker.Result.success(), wifi.await())
                val connected = scheduler.scheduled.single { !it.wifiOnly }
                val worker = TrackDownloadWorker(context, params(0, accountKey = account, tracks = connected.trackIndexes))
                assertEquals(ListenableWorker.Result.success(), worker.doWork())
                assertEquals(List(3) { DownloadStatus.COMPLETED.name }, dao.getForBook("li_1").map { it.status })
                assertEquals((0..2).map { "/file/$it/download" }, requests)
            } finally {
                database.close()
            }
        }

    @Test
    fun `session expiry does not spend transfer attempts before the same account signs back in`() =
        runTest {
            val database = TestDatabase.create()
            try {
                val sessions = DownloadTestSessions()
                val account = downloadTestSession.accountKey
                val validSession = mockk<GetValidSessionUseCase> { coEvery { this@mockk.invoke() } answers { sessions.session.value } }
                val dao = database.trackDownloadDao()
                val locks = AccountDataLock()
                val files = temporaryFiles.newFolder()
                val store = DownloadFileStore(files)
                val scheduler = FakeDownloadWorkScheduler()
                val repository =
                    DownloadRepositoryImpl(
                        dao,
                        database.audiobookDetailDao(),
                        store,
                        StorageMeter(temporaryFiles.newFolder(), files),
                        scheduler,
                        sessions,
                        locks,
                        Dispatchers.Unconfined,
                        backgroundScope,
                    )
                val client = OkHttpClient.Builder().addInterceptor { throw IOException("connection failed") }.build()
                val batcher =
                    TrackBatchDownloader(
                        dao,
                        database.audiobookDetailDao(),
                        store,
                        RemoteFileDownloader(client, Dispatchers.Unconfined),
                        DownloadBookLocks(),
                        locks,
                        Dispatchers.Unconfined,
                    )
                val access = mockk<LocalNetworkAccess> { every { granted } returns MutableStateFlow(true) }
                dao.upsert(testTrackDownloadEntity(audiobookId = "li_1"))
                database.audiobookDetailDao().upsertDetail(
                    AudiobookDetailEntity("li_1", "lib", "Book", "", "", null, 100L, null, 0L),
                )
                database.audiobookDetailDao().upsertTracks(
                    listOf(AudiobookTrackEntity("li_1", 0, 0L, 100L, "Track", "https://example.com/file/0", "audio/mpeg")),
                )
                entryPoint(
                    mockk<DownloadWorkerEntryPoint> {
                        every { offlineModeState() } returns mockk { every { isEnabled } returns flowOf(false) }
                        every { sessionStore() } returns sessions
                        every { getValidSession() } returns validSession
                        every { batchDownloader() } returns batcher
                    },
                )
                sessions.clearSession()
                val follower = backgroundScope.launch { repository.followLocalNetworkDownloads(access, flowOf(false)) }
                try {
                    assertEquals(account, sessions.dataOwner())
                    repeat(6) { attempt ->
                        assertEquals(
                            ListenableWorker.Result.success(),
                            TrackDownloadWorker(context, params(attempt, accountKey = account)).doWork(),
                        )
                    }
                    assertEquals(DownloadStatus.QUEUED.name, dao.getTrack("li_1", 0)?.status)
                    sessions.saveSession(downloadTestSession.copy(signInId = "replacement"))
                    withTimeout(5_000) { while (scheduler.scheduled.isEmpty()) yield() }
                    assertEquals(FakeDownloadWorkScheduler.Scheduled("li_1", listOf(0), false), scheduler.scheduled.single())
                    assertEquals(
                        ListenableWorker.Result.retry(),
                        TrackDownloadWorker(context, params(0, accountKey = account)).doWork(),
                    )
                    assertEquals(DownloadStatus.QUEUED.name, dao.getTrack("li_1", 0)?.status)
                } finally {
                    follower.cancelAndJoin()
                }
            } finally {
                database.close()
            }
        }

    @Test
    fun `work for the previous account exits before starting the batch`() =
        runTest {
            entryPoint(
                mockk<DownloadWorkerEntryPoint> {
                    every { sessionStore() } returns DownloadTestSessions()
                    every { offlineModeState() } returns mockk { every { isEnabled } returns flowOf(false) }
                },
            )
            assertEquals(
                ListenableWorker.Result.success(),
                TrackDownloadWorker(context, params(0, accountKey = "previous-account")).doWork(),
            )
            assertEquals(0, logged.entries.size)
        }

    @Test
    fun `the two network chains post different foreground notifications and both can cancel the book`() =
        runTest {
            entryPoint(
                mockk<DownloadWorkerEntryPoint> {
                    every { offlineModeState() } returns mockk { every { isEnabled } returns flowOf(false) }
                    every { sessionStore() } returns DownloadTestSessions()
                    every { getValidSession() } returns mockk()
                    every { batchDownloader() } returns
                        mockk {
                            coEvery { downloadBatch(any(), any(), any(), any(), any(), any(), any()) } returns BatchResult(false, false)
                        }
                },
            )
            val connected = mutableListOf<ForegroundInfo>()
            val wifi = mutableListOf<ForegroundInfo>()
            assertEquals(ListenableWorker.Result.success(), TrackDownloadWorker(context, params(0, foreground = connected)).doWork())
            assertEquals(
                ListenableWorker.Result.success(),
                TrackDownloadWorker(context, params(0, wifiOnly = true, foreground = wifi)).doWork(),
            )
            assertNotEquals(connected.single().notificationId, wifi.single().notificationId)
            assertEquals(
                connected
                    .single()
                    .notification.actions
                    .single()
                    .actionIntent,
                wifi
                    .single()
                    .notification.actions
                    .single()
                    .actionIntent,
            )
        }

    @Test
    fun `permission granted during a batch recovers only that batch's denied tracks`() =
        runTest {
            val accessGranted = MutableStateFlow(false)
            val repository =
                mockk<DownloadRepositoryImpl> {
                    coEvery { resumeDownloads("li_1", listOf(1), downloadTestSession.accountKey) } returns
                        Unit
                }
            entryPoint(
                mockk<DownloadWorkerEntryPoint> {
                    every { offlineModeState() } returns mockk { every { isEnabled } returns flowOf(false) }
                    every { sessionStore() } returns DownloadTestSessions()
                    every { getValidSession() } returns mockk()
                    every { localNetworkAccess() } returns mockk { every { granted } returns accessGranted }
                    every { downloadRecovery() } returns repository
                    every { batchDownloader() } returns
                        mockk {
                            coEvery { downloadBatch(any(), any(), any(), any(), any(), any(), any()) } answers {
                                accessGranted.value = true
                                BatchResult(retryNeeded = false, aborted = false, deniedTrackIndexes = listOf(1))
                            }
                        }
                },
            )
            assertEquals(ListenableWorker.Result.success(), TrackDownloadWorker(context, params(0)).doWork())
            coVerify(exactly = 1) { repository.resumeDownloads("li_1", listOf(1), downloadTestSession.accountKey) }
            coVerify(exactly = 0) { repository.resumeDownloads() }
        }

    @Test
    fun `a download that throws outside its tracks fails the run and logs the attempt`() =
        runTest {
            val error = IllegalStateException("settings unreadable")
            entryPoint(mockk<DownloadWorkerEntryPoint> { every { offlineModeState() } returns mockk { every { isEnabled } throws error } })
            val result = TrackDownloadWorker(context, params(attemptsBefore = 0)).doWork()
            assertEquals(ListenableWorker.Result.failure(), result)
            val warning = logged.entries.single { it.priority == Log.WARN }
            assertEquals("TrackDownloadWorker failed unexpectedly on attempt 1 (IllegalStateException)", warning.message)
            assertNull(warning.throwable)
        }
}
