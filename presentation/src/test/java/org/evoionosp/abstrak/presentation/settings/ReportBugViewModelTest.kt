package org.evoionosp.abstrak.presentation.settings
import androidx.lifecycle.viewModelScope
import app.cash.turbine.test
import java.net.URLDecoder
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.evoionosp.abstrak.domain.diagnostics.AppEnvironment
import org.evoionosp.abstrak.domain.diagnostics.DiagnosticsRepository
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.snackbar.SnackbarType
import org.evoionosp.abstrak.presentation.ui.message.SnackbarController
import org.evoionosp.abstrak.presentation.ui.message.SnackbarMessage
import org.evoionosp.abstrak.presentation.ui.message.UiText
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ReportBugViewModelTest {
    private val diagnostics = FakeDiagnosticsRepository()
    private val snackbar = SnackbarController()
    private val dispatcher = UnconfinedTestDispatcher()

    private fun viewModel() = ReportBugViewModel(diagnostics, snackbar, CoroutineScope(dispatcher), dispatcher)

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `sharing writes the report, then asks for the share sheet with it`() =
        runTest {
            val report = CompletableDeferred<String?>()
            diagnostics.report = { report.await() }
            val viewModel = viewModel()
            viewModel.events.test {
                viewModel.shareDiagnostics()
                assertTrue(viewModel.uiState.value.isWritingReport)
                // a second tap while the report is written does nothing more
                viewModel.shareDiagnostics()
                report.complete(SHARED_URI)
                assertEquals(ReportBugEvent.ShareReport(SHARED_URI), awaitItem())
                expectNoEvents()
            }
            assertFalse(viewModel.uiState.value.isWritingReport)
            assertEquals(1, diagnostics.reportsWritten)
        }

    @Test
    fun `a report that can't be written says so instead of sharing`() =
        runTest {
            diagnostics.report = { null }
            val viewModel = viewModel()
            viewModel.events.test {
                viewModel.shareDiagnostics()
                expectNoEvents()
            }
            assertEquals(
                SnackbarMessage(UiText.Resource(R.string.report_bug_share_failed), SnackbarType.ERROR),
                snackbar.messages.first(),
            )
            assertFalse(viewModel.uiState.value.isWritingReport)
        }

    @Test
    fun `saving writes the report to the picked file, then offers the device's copy to open`() =
        runTest {
            val saved = CompletableDeferred<String?>()
            diagnostics.save = { saved.await() }
            val viewModel = viewModel()
            viewModel.events.test {
                viewModel.saveDiagnostics(PICKED_URI)
                assertTrue(viewModel.uiState.value.isWritingReport)
                viewModel.saveDiagnostics(PICKED_URI)
                viewModel.shareDiagnostics()
                expectNoEvents()
                saved.complete(SHARED_URI)
                assertEquals(ReportBugEvent.ReportSaved(SHARED_URI), awaitItem())
                expectNoEvents()
            }
            assertFalse(viewModel.uiState.value.isWritingReport)
            assertEquals(listOf(PICKED_URI), diagnostics.savedTo)
            assertEquals(0, diagnostics.reportsWritten)
        }

    @Test
    fun `a report that can't be saved says so`() =
        runTest {
            diagnostics.save = { null }
            val viewModel = viewModel()
            viewModel.events.test {
                viewModel.saveDiagnostics(PICKED_URI)
                expectNoEvents()
            }
            assertEquals(
                SnackbarMessage(UiText.Resource(R.string.report_bug_save_failed), SnackbarType.ERROR),
                snackbar.messages.first(),
            )
            assertFalse(viewModel.uiState.value.isWritingReport)
        }

    @Test
    fun `leaving the page doesn't cut a save short`() =
        runTest {
            val writing = CompletableDeferred<Unit>()
            var finished = false
            diagnostics.save = {
                writing.await()
                finished = true
                SHARED_URI
            }
            val viewModel = viewModel()
            viewModel.saveDiagnostics(PICKED_URI)
            viewModel.viewModelScope.cancel()
            writing.complete(Unit)
            assertTrue(finished)
        }

    @Test
    fun `opening an issue asks for the bug report form with this build and device`() =
        runTest {
            val viewModel = viewModel()
            viewModel.events.test {
                viewModel.openIssue()
                assertEquals(ReportBugEvent.OpenIssue(newIssueUrl(diagnostics.environment)), awaitItem())
            }
        }

    @Test
    fun `the issue URL fills in the form's fields, encoded, and nothing else`() {
        val url = newIssueUrl(diagnostics.environment)
        assertEquals(
            "https://github.com/evoionosp/abstrak-android/issues/new?template=bug_report.yml" +
                "&app-version=0.1.1-foss-release+%28101%29" +
                "&android-version=Android+14+%28API+34%29" +
                "&device=Google+Pixel+8+Pro",
            url,
        )
        val fields =
            url.substringAfter('?').split('&').associate { field ->
                field.substringBefore('=') to URLDecoder.decode(field.substringAfter('='), "UTF-8")
            }
        assertEquals(
            mapOf(
                "template" to "bug_report.yml",
                "app-version" to "0.1.1-foss-release (101)",
                "android-version" to "Android 14 (API 34)",
                "device" to "Google Pixel 8 Pro",
            ),
            fields,
        )
    }

    @Test
    fun `characters that mean something in a URL are encoded`() {
        val url = newIssueUrl(diagnostics.environment.copy(manufacturer = "A&B", model = "X=1 #2?"))
        assertTrue(url.endsWith("&device=A%26B+X%3D1+%232%3F"))
    }

    private class FakeDiagnosticsRepository : DiagnosticsRepository {
        override val environment =
            AppEnvironment(
                versionName = "0.1.1-foss-release",
                versionCode = 101,
                androidRelease = "14",
                apiLevel = 34,
                manufacturer = "Google",
                model = "Pixel 8 Pro",
                installer = null,
            )
        var report: suspend () -> String? = { SHARED_URI }
        var save: suspend () -> String? = { SHARED_URI }
        var reportsWritten = 0
        val savedTo = mutableListOf<String>()

        override suspend fun writeReport(): String? {
            reportsWritten++
            return report()
        }

        override fun reportFileName() = "abstrak-diagnostics-20261130-234501.log"

        override suspend fun saveReport(uri: String): String? {
            savedTo += uri
            return save()
        }
    }

    private companion object {
        const val SHARED_URI = "content://org.evoionosp.abstrak.diagnostics/diagnostics/abstrak-diagnostics-20261130-234501.log"
        const val PICKED_URI = "content://com.android.providers.downloads.documents/document/42"
    }
}
