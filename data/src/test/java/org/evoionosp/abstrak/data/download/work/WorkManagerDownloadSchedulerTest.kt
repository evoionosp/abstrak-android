package org.evoionosp.abstrak.data.download.work
import androidx.concurrent.futures.CallbackToFutureAdapter
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.Operation
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import java.util.UUID
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.data.test.downloadTestSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WorkManagerDownloadSchedulerTest {
    private val pending = mutableMapOf<String, MutableList<WorkInfo>>()
    private val enqueued = mutableListOf<Pair<String, OneTimeWorkRequest>>()
    private val workManager = mockk<WorkManager>()
    private val account = downloadTestSession.accountKey
    private val scheduler = WorkManagerDownloadScheduler { workManager }

    init {
        every { workManager.getWorkInfosForUniqueWorkFlow(any()) } answers {
            flowOf(pending[firstArg<String>()].orEmpty().toList())
        }
        every { workManager.enqueueUniqueWork(any(), ExistingWorkPolicy.APPEND_OR_REPLACE, any<OneTimeWorkRequest>()) } answers {
            val name = firstArg<String>()
            val request = thirdArg<OneTimeWorkRequest>()
            enqueued += name to request
            val tracks = request.tags.filter { it.startsWith("download-track-") }
            val network = if (name.contains(":wifi:")) NetworkType.UNMETERED else NetworkType.CONNECTED
            pending.getOrPut(name, ::mutableListOf) += workInfo(network, tracks.toSet())
            mockk {
                every { result } returns
                    CallbackToFutureAdapter.getFuture { completion ->
                        completion.set(Operation.SUCCESS)
                        Unit
                    }
            }
        }
    }

    @Test
    fun `connected recovery uses a separate chain from pending Wi-Fi work for the same book`() =
        runTest {
            scheduler.scheduleBook("book", listOf(0), wifiOnly = true, account)
            scheduler.resumeBook("book", listOf(1), wifiOnly = false, account)
            assertEquals(2, enqueued.size)
            assertNotEquals(enqueued[0].first, enqueued[1].first)
            assertEquals(listOf("download-track-1"), enqueued[1].second.tags.filter { it.startsWith("download-track-") })
        }

    @Test
    fun `a pending track from a different account does not cover recovery`() =
        runTest {
            val chain = WorkManagerDownloadScheduler.uniqueName("book", wifiOnly = false)
            pending[chain] = mutableListOf(workInfo(NetworkType.CONNECTED, setOf("download-track-1"), accountKey = "prior-account"))
            scheduler.resumeBook("book", listOf(1), wifiOnly = false, account)
            assertEquals(chain, enqueued.single().first)
            assertEquals(
                account,
                enqueued
                    .single()
                    .second.workSpec.input
                    .getString(TrackDownloadWorker.KEY_ACCOUNT),
            )
        }

    @Test
    fun `grant and worker recovery enqueue a denied track once and leave covered tracks alone`() =
        runTest {
            val chain = WorkManagerDownloadScheduler.uniqueName("book", wifiOnly = false)
            pending[chain] =
                mutableListOf(
                    workInfo(NetworkType.CONNECTED, setOf("download-track-0", "download-track-1"), denied = intArrayOf(1)),
                    workInfo(NetworkType.CONNECTED, setOf("download-track-2")),
                )
            val collector = async { scheduler.resumeBook("book", listOf(0, 1, 2), wifiOnly = false, account) }
            val fallback = async { scheduler.resumeBook("book", listOf(1), wifiOnly = false, account) }
            collector.await()
            fallback.await()
            assertEquals(listOf(chain), enqueued.map { it.first })
            assertEquals(
                listOf("download-track-1"),
                enqueued
                    .single()
                    .second.tags
                    .filter { it.startsWith("download-track-") },
            )
        }

    @Test
    fun `cancelling a book ends both its chains, and one an older version of the app queued`() {
        val cancelled = mutableListOf<String>()
        every { workManager.cancelUniqueWork(capture(cancelled)) } returns mockk()
        scheduler.cancelBook("book")
        assertEquals(setOf("downloads:connected:book", "downloads:wifi:book", "download-book"), cancelled.toSet())
    }

    @Test
    fun `cancelling them all goes by a tag every batch has`() =
        runTest {
            val tag = slot<String>()
            every { workManager.cancelAllWorkByTag(capture(tag)) } returns mockk()
            scheduler.scheduleBook("book-1", listOf(0), wifiOnly = true, account)
            scheduler.scheduleBook("book-2", listOf(0), wifiOnly = false, account)
            scheduler.cancelAll()
            assertEquals(2, enqueued.size)
            assertTrue(enqueued.all { (_, request) -> tag.captured in request.tags })
        }

    private fun workInfo(
        network: NetworkType,
        tags: Set<String>,
        denied: IntArray = intArrayOf(),
        accountKey: String = account,
    ) = WorkInfo(
        id = UUID.randomUUID(),
        state = if (denied.isEmpty()) WorkInfo.State.ENQUEUED else WorkInfo.State.RUNNING,
        constraints = Constraints.Builder().setRequiredNetworkType(network).build(),
        tags = tags.filterNot { it.startsWith("download-account-") }.toSet() + WorkManagerDownloadScheduler.accountTag(accountKey),
        progress = workDataOf(TrackDownloadWorker.KEY_UNCOVERED_TRACKS to denied),
    )
}
