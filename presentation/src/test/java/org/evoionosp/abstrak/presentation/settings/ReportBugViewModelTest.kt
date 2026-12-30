package org.evoionosp.abstrak.presentation.settings
import app.cash.turbine.test
import java.net.URLDecoder
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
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
            val viewModel = ReportBugViewModel(diagnostics, snackbar)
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
            val viewModel = ReportBugViewModel(diagnostics, snackbar)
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
    fun `opening an issue asks for the bug report form with this build and device`() =
        runTest {
            val viewModel = ReportBugViewModel(diagnostics, snackbar)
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
        var reportsWritten = 0

        override suspend fun writeReport(): String? {
            reportsWritten++
            return report()
        }
    }

    private companion object {
        const val SHARED_URI = "content://org.evoionosp.abstrak.diagnostics/diagnostics/abstrak-diagnostics-20261130-234501.txt"
    }
}
