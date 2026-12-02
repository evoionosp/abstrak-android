package org.evoionosp.abstrak.data.diagnostics
import android.app.ActivityManager
import android.app.ActivityManager.RunningAppProcessInfo
import android.app.ApplicationExitInfo
import android.content.Context
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import java.io.IOException
import java.time.ZoneId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.data.test.CapturingTree
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowActivityManager
import timber.log.Timber

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppExitRecorderTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val files by lazy { DiagnosticsFiles(folder.newFolder("no_backup"), folder.newFolder("cache")) }
    private val zone = ZoneId.of("America/Los_Angeles")
    private var history = emptyList<AppExit>()
    private val recorder by lazy { AppExitRecorder(files, { history }, { zone }, UnconfinedTestDispatcher()) }
    private val logged = CapturingTree()

    @Before
    fun plant() {
        Timber.plant(logged)
    }

    @After
    fun uproot() {
        Timber.uproot(logged)
    }

    private fun exit(
        reason: Int,
        atMillis: Long,
        importance: Int = RunningAppProcessInfo.IMPORTANCE_FOREGROUND,
        description: String? = null,
        status: Int = 0,
        trace: String? = null,
        onTraceOpened: () -> Unit = {},
    ) = AppExit(reason, atMillis, importance, status, description) {
        onTraceOpened()
        trace?.byteInputStream()
    }

    private fun recorded() = AppExitRecorder.recordedExits(files.exits)

    @Test
    fun `an ANR, a native crash and kills while the app was in use are recorded, newest first`() =
        runTest {
            history =
                listOf(
                    exit(ApplicationExitInfo.REASON_ANR, NOV_29_0814, description = "Input dispatching timed out"),
                    exit(
                        ApplicationExitInfo.REASON_CRASH_NATIVE,
                        NOV_29_0814 + 60_000,
                        description = "crash",
                        status = 6,
                    ),
                    exit(
                        ApplicationExitInfo.REASON_LOW_MEMORY,
                        NOV_29_0814 + 120_000,
                        importance = RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE,
                        description = "lmk",
                    ),
                    exit(
                        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE,
                        NOV_29_0814 + 180_000,
                        importance = RunningAppProcessInfo.IMPORTANCE_CACHED,
                        description = "excessive cpu",
                    ),
                )
            recorder.recordNewExits()
            val records = recorded()
            assertEquals(4, records.size)
            assertEquals(
                listOf(
                    "Ended: 2026-11-29 08:17:03.120 -08:00",
                    "Reason: killed by the system for excessive resource use",
                    "State: in the background, idle (importance 400)",
                    "Description: excessive cpu",
                ),
                records[0].lines().take(4),
            )
            assertEquals(
                listOf(
                    "Ended: 2026-11-29 08:16:03.120 -08:00",
                    "Reason: killed by the system for low memory",
                    "State: in the background, playing or downloading (importance 125)",
                ),
                records[1].lines().take(3),
            )
            assertTrue(records[2].startsWith("Ended: 2026-11-29 08:15:03.120 -08:00\nReason: native crash\n"))
            assertTrue(
                records[3].startsWith(
                    "Ended: 2026-11-29 08:14:03.120 -08:00\nReason: ANR, the app stopped responding\n" +
                        "State: in the foreground (importance 100)\nDescription: Input dispatching timed out\n",
                ),
            )
            assertEquals(4, logged.entries.count { it.priority == Log.INFO && "Recorded how an earlier run ended" in it.message })
        }

    @Test
    fun `normal exits, Java crashes and the system reclaiming an idle app aren't recorded`() =
        runTest {
            history =
                listOf(
                    ApplicationExitInfo.REASON_EXIT_SELF,
                    ApplicationExitInfo.REASON_USER_REQUESTED,
                    ApplicationExitInfo.REASON_USER_STOPPED,
                    ApplicationExitInfo.REASON_PACKAGE_UPDATED,
                    ApplicationExitInfo.REASON_PERMISSION_CHANGE,
                    ApplicationExitInfo.REASON_DEPENDENCY_DIED,
                    ApplicationExitInfo.REASON_CRASH,
                    ApplicationExitInfo.REASON_UNKNOWN,
                ).mapIndexed { index, reason -> exit(reason, NOV_29_0814 + index) } +
                listOf(
                    exit(
                        ApplicationExitInfo.REASON_LOW_MEMORY,
                        NOV_29_0814 + 100,
                        importance = RunningAppProcessInfo.IMPORTANCE_CACHED,
                    ),
                    exit(
                        ApplicationExitInfo.REASON_SIGNALED,
                        NOV_29_0814 + 101,
                        importance = RunningAppProcessInfo.IMPORTANCE_CACHED,
                        status = 9,
                    ),
                )
            recorder.recordNewExits()
            assertTrue(recorded().isEmpty())
        }

    @Test
    fun `a kill by a signal while in use names the signal`() =
        runTest {
            history =
                listOf(
                    exit(
                        ApplicationExitInfo.REASON_SIGNALED,
                        NOV_29_0814,
                        importance = RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE,
                        status = 9,
                    ),
                )
            recorder.recordNewExits()
            assertTrue("Reason: killed by signal 9\n" in recorded().single())
        }

    @Test
    fun `each exit is recorded once, and the next start records only the ones since`() =
        runTest {
            val first = exit(ApplicationExitInfo.REASON_ANR, NOV_29_0814, description = "first")
            history = listOf(first)
            recorder.recordNewExits()
            files.exits
                .listFiles()!!
                .single()
                .delete()
            history = listOf(first, exit(ApplicationExitInfo.REASON_ANR, NOV_29_0814 + 1_000, description = "second"))
            recorder.recordNewExits()
            assertEquals(listOf("second"), recorded().map { it.lines()[3].removePrefix("Description: ") })
        }

    @Test
    fun `an ANR keeps an excerpt of its trace, the main thread first and nothing private`() =
        runTest {
            history = listOf(exit(ApplicationExitInfo.REASON_ANR, NOV_29_0814, trace = ANR_TRACE))
            recorder.recordNewExits()
            val record = recorded().single()
            val trace = record.substringAfter("Trace, main thread first:\n")
            assertTrue(trace.startsWith("\"main\" prio=5 tid=1 Blocked\n"))
            assertTrue("  at org.evoionosp.abstrak.data.session.SessionDataStore.write(SessionDataStore.kt:85)" in trace)
            assertTrue(trace.indexOf("----- pid 4242") > trace.indexOf("\"main\""))
            assertTrue("\"OkHttp <server>\" daemon prio=5 tid=21 Native" in trace)
            assertFalse("abs.example.com" in record)
        }

    @Test
    fun `a long ANR trace is cut at about 32 KB`() {
        val threads = (1..2_000).joinToString("\n\n") { "\"pool-$it\" prio=5 tid=$it Waiting\n  at java.lang.Object.wait(Native method)" }
        val excerpt =
            anrTraceExcerpt("\"main\" prio=5 tid=1 Native\n  at android.os.MessageQueue.nativePollOnce(Native method)\n\n$threads")
        assertTrue(excerpt.length <= 32 * 1024 + 40)
        assertTrue(excerpt.startsWith("\"main\" prio=5 tid=1 Native\n"))
        assertTrue(excerpt.endsWith("\n(trace cut at 32 KB)"))
    }

    @Test
    fun `a native crash records its reason and description, never its tombstone`() =
        runTest {
            var traceOpened = false
            history =
                listOf(
                    exit(
                        ApplicationExitInfo.REASON_CRASH_NATIVE,
                        NOV_29_0814,
                        description = "crash",
                        trace = "binary tombstone",
                        onTraceOpened = { traceOpened = true },
                    ),
                )
            recorder.recordNewExits()
            assertFalse(traceOpened)
            assertFalse("Trace" in recorded().single())
        }

    @Test
    fun `only the newest five records are kept`() =
        runTest {
            history = (0 until 7).map { exit(ApplicationExitInfo.REASON_ANR, NOV_29_0814 + it * 1_000L, description = "anr $it") }
            recorder.recordNewExits()
            assertEquals((6 downTo 2).map { "anr $it" }, recorded().map { it.lines()[3].removePrefix("Description: ") })
        }

    @Test
    fun `a history that can't be read is logged, never thrown`() =
        runTest {
            val failing = AppExitRecorder(files, { throw IOException("binder died") }, { zone }, UnconfinedTestDispatcher())
            failing.recordNewExits()
            val warning = logged.entries.single()
            assertEquals(Log.WARN, warning.priority)
            assertTrue(warning.throwable is IOException)
        }

    @Test
    fun `the exits Android keeps are read through ActivityManager`() =
        runTest {
            val context = ApplicationProvider.getApplicationContext<Context>()
            shadowOf(context.getSystemService(ActivityManager::class.java)).addApplicationExitInfo(
                ShadowActivityManager.ApplicationExitInfoBuilder
                    .newBuilder()
                    .setProcessName(context.packageName)
                    .setReason(ApplicationExitInfo.REASON_ANR)
                    .setTimestamp(NOV_29_0814)
                    .setImportance(RunningAppProcessInfo.IMPORTANCE_FOREGROUND)
                    .setDescription("Input dispatching timed out")
                    .setTraceInputStream("\"main\" prio=5 tid=1 Blocked\n  at java.lang.Object.wait(Native method)\n".byteInputStream())
                    .build(),
            )
            val files = DiagnosticsFiles(context)
            AppExitRecorder(context, files, UnconfinedTestDispatcher(testScheduler)).recordNewExits()
            val record = AppExitRecorder.recordedExits(files.exits).single()
            assertTrue(record.startsWith("Ended: "))
            assertTrue("Reason: ANR, the app stopped responding\n" in record)
            assertTrue("Trace, main thread first:\n\"main\" prio=5 tid=1 Blocked" in record)
        }

    private companion object {
        /** 2026-11-29 08:14:03.120 in Los Angeles. */
        const val NOV_29_0814 = 1_795_968_843_120L

        val ANR_TRACE =
            """
            ----- pid 4242 at 2026-11-29 08:14:03.120-0800 -----
            Cmd line: org.evoionosp.abstrak

            "OkHttp https://abs.example.com/api/items/li_1" daemon prio=5 tid=21 Native
              | group="main" sCount=1 ucsCount=0 flags=1 obj=0x13c40000 self=0xb40000781a2d1000
              at java.net.SocketInputStream.socketRead0(Native method)

            "main" prio=5 tid=1 Blocked
              | group="main" sCount=1 ucsCount=0 flags=1 obj=0x72a4d6b8 self=0xb400007b1f8a3be0
              at org.evoionosp.abstrak.data.session.SessionDataStore.write(SessionDataStore.kt:85)
              - waiting to lock <0x0d4a7b5c> (a java.lang.Object) held by thread 21

            ----- end 4242 -----
            """.trimIndent()
    }
}
