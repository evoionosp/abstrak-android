package org.evoionosp.abstrak.presentation.settings
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.evoionosp.abstrak.domain.diagnostics.AppEnvironment
import org.evoionosp.abstrak.domain.diagnostics.DiagnosticsRepository
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.snackbar.SnackbarType
import org.evoionosp.abstrak.presentation.ui.message.LocalSnackbarController
import org.evoionosp.abstrak.presentation.ui.message.SnackbarController
import org.evoionosp.abstrak.presentation.ui.message.SnackbarMessage
import org.evoionosp.abstrak.presentation.ui.message.UiText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "h1200dp")
class ReportBugRouteTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val opened = mutableListOf<String>()
    private val recordingUriHandler = uriHandler { opened += it }
    private val snackbar = SnackbarController()

    @Test
    fun `the page says what the file holds and offers its actions as buttons`() {
        show()
        composeRule.onNodeWithText(string(R.string.report_bug_intro)).assertExists()
        composeRule.onNodeWithText(string(R.string.report_bug_diagnostics_intro), substring = true).assertExists()
        listOf(R.string.report_bug_save, R.string.report_bug_share, R.string.report_bug_open_issue).forEach { label ->
            composeRule
                .onNode(hasText(string(label)) and hasClickAction() and isButton())
                .assertIsEnabled()
        }
    }

    @Test
    fun `the privacy promise is the last paragraph, in bold`() {
        show()
        val privacy = string(R.string.report_bug_diagnostics_privacy)
        val text =
            composeRule
                .onNodeWithText(privacy, substring = true)
                .fetchSemanticsNode()
                .config[SemanticsProperties.Text]
                .single()
        assertEquals("${string(R.string.report_bug_diagnostics_intro)}\n\n$privacy", text.text)
        val start = text.length - privacy.length
        assertTrue(text.spanStyles.any { it.start == start && it.end == text.length && it.item.fontWeight == FontWeight.Bold })
    }

    @Test
    fun `save diagnostics asks where to keep the file, under a name that ends in log`() {
        show()
        val picker = pickPlace()
        assertEquals(Intent.ACTION_CREATE_DOCUMENT, picker.action)
        assertEquals("abstrak-diagnostics-20261130-234501.log", picker.getStringExtra(Intent.EXTRA_TITLE))
        // as text/plain, Android adds .txt to a name in .log
        assertEquals("text/x-log", picker.type)
        assertNull(nextMessage())
    }

    @Test
    fun `the picked file gets the report, and the message opens the app's copy as text, to read only`() {
        val diagnostics = FakeDiagnosticsRepository()
        show(diagnostics = diagnostics)
        answer(pickPlace(), Activity.RESULT_OK, PICKED_URI)
        assertEquals(listOf(PICKED_URI), diagnostics.savedTo)
        val message = nextMessage()!!
        assertEquals(UiText.Resource(R.string.report_bug_saved), message.text)
        assertEquals(SnackbarType.SUCCESS, message.type)
        assertEquals(UiText.Resource(R.string.report_bug_open), message.action!!.label)

        message.action.onAction()
        val view = shadowOf(composeRule.activity.application).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, view.action)
        // not the picked file, whose type Android can't tell from .log: its text viewers don't show it
        assertEquals(Uri.parse(SHARED_URI), view.data)
        assertEquals("text/plain", view.type)
        assertTrue(view.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertEquals(0, view.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
    }

    @Test
    fun `backing out of the file picker saves nothing`() {
        val diagnostics = FakeDiagnosticsRepository()
        show(diagnostics = diagnostics)
        answer(pickPlace(), Activity.RESULT_CANCELED, null)
        assertEquals(emptyList<String>(), diagnostics.savedTo)
        assertNull(nextMessage())
    }

    @Test
    fun `without a file picker, saving says it couldn't rather than crash`() {
        show()
        shadowOf(composeRule.activity.application).checkActivities(true)
        composeRule.onNodeWithText(string(R.string.report_bug_save)).performClick()
        composeRule.waitForIdle()
        assertEquals(SnackbarMessage(UiText.Resource(R.string.report_bug_save_failed), SnackbarType.ERROR), nextMessage())
    }

    @Test
    fun `without an app that reads text, opening the saved file says so rather than crash`() {
        show()
        answer(pickPlace(), Activity.RESULT_OK, PICKED_URI)
        shadowOf(composeRule.activity.application).checkActivities(true)
        nextMessage()!!.action!!.onAction()
        assertEquals(SnackbarMessage(UiText.Resource(R.string.report_bug_open_failed), SnackbarType.ERROR), nextMessage())
    }

    @Test
    fun `share diagnostics opens the share sheet with the report, readable only by the app it goes to`() {
        show()
        composeRule.onNodeWithText(string(R.string.report_bug_share)).performClick()
        composeRule.waitForIdle()
        val chooser = shadowOf(composeRule.activity).nextStartedActivity
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        assertEquals(string(R.string.report_bug_share), chooser.getCharSequenceExtra(Intent.EXTRA_TITLE).toString())
        val send = chooser.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!
        assertEquals(Intent.ACTION_SEND, send.action)
        assertEquals("text/plain", send.type)
        assertEquals(Uri.parse(SHARED_URI), send.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java))
        assertTrue(send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertEquals(0, send.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
    }

    @Test
    fun `the share chooser waits until the activity is started again`() {
        val written = CompletableDeferred<String>()
        val diagnostics =
            object : DiagnosticsRepository by FakeDiagnosticsRepository() {
                override suspend fun writeReport(): String = written.await()
            }
        show(diagnostics = diagnostics)
        composeRule.onNodeWithText(string(R.string.report_bug_share)).performClick()
        val activity = composeRule.activity
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        written.complete(SHARED_URI)
        composeRule.waitForIdle()
        assertNull(shadowOf(activity).nextStartedActivity)
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        composeRule.waitForIdle()
        assertEquals(Intent.ACTION_CHOOSER, shadowOf(activity).nextStartedActivity.action)
        assertNull(shadowOf(activity).nextStartedActivity)
    }

    @Test
    fun `save and share wait while the report is written`() {
        composeRule.setContent {
            ReportBugScreen(
                state = ReportBugUiState(isWritingReport = true),
                onBackClick = {},
                onSaveDiagnostics = {},
                onShareDiagnostics = {},
                onOpenIssue = {},
            )
        }
        composeRule.onNode(hasText(string(R.string.report_bug_save)) and hasClickAction()).assertIsNotEnabled()
        composeRule.onNode(hasText(string(R.string.report_bug_share)) and hasClickAction()).assertIsNotEnabled()
        composeRule.onNode(hasText(string(R.string.report_bug_open_issue)) and hasClickAction()).assertIsEnabled()
    }

    @Test
    fun `open an issue goes to the bug report form with this build and device`() {
        show(uriHandler = recordingUriHandler)
        composeRule.onNodeWithText(string(R.string.report_bug_open_issue)).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(newIssueUrl(ENVIRONMENT)), opened)
        assertNull(shadowOf(composeRule.activity).nextStartedActivity)
    }

    @Test
    fun `without a browser, open an issue does nothing rather than crash`() {
        var tries = 0
        show(
            uriHandler =
                uriHandler {
                    tries++
                    // Compose's handler says so this way, older ones with ActivityNotFoundException
                    if (tries == 1) throw IllegalArgumentException("Can't open $it.") else throw ActivityNotFoundException()
                },
        )
        repeat(2) {
            composeRule.onNodeWithText(string(R.string.report_bug_open_issue)).performClick()
            composeRule.waitForIdle()
        }
        assertEquals(2, tries)
        composeRule.onNodeWithText(string(R.string.report_bug_open_issue)).assertExists()
    }

    private fun show(
        uriHandler: UriHandler = recordingUriHandler,
        diagnostics: DiagnosticsRepository = FakeDiagnosticsRepository(),
    ) {
        val viewModel =
            ReportBugViewModel(diagnostics, snackbar, CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined)
        composeRule.setContent {
            CompositionLocalProvider(
                LocalSnackbarController provides snackbar,
                LocalUriHandler provides uriHandler,
            ) {
                ReportBugRoute(onBackClick = {}, viewModel = viewModel)
            }
        }
        composeRule.waitForIdle()
    }

    /** Taps Save diagnostics, and returns what opens for the user to pick the file's place. */
    private fun pickPlace(): Intent {
        composeRule.onNodeWithText(string(R.string.report_bug_save)).performClick()
        composeRule.waitForIdle()
        return shadowOf(composeRule.activity).nextStartedActivityForResult.intent
    }

    private fun answer(
        picker: Intent,
        result: Int,
        uri: String?,
    ) {
        composeRule.runOnUiThread {
            shadowOf(composeRule.activity).receiveResult(picker, result, uri?.let { Intent().setData(Uri.parse(it)) })
        }
        composeRule.waitForIdle()
    }

    private fun nextMessage(): SnackbarMessage? = runBlocking { withTimeoutOrNull(500) { snackbar.messages.first() } }

    private fun uriHandler(open: (String) -> Unit) =
        object : UriHandler {
            override fun openUri(uri: String) = open(uri)
        }

    private fun isButton() = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)

    private fun string(id: Int): String = composeRule.activity.getString(id)

    private class FakeDiagnosticsRepository : DiagnosticsRepository {
        override val environment = ENVIRONMENT

        val savedTo = mutableListOf<String>()

        override suspend fun writeReport(): String = SHARED_URI

        override fun reportFileName() = "abstrak-diagnostics-20261130-234501.log"

        override suspend fun saveReport(uri: String): String {
            savedTo += uri
            return SHARED_URI
        }
    }

    private companion object {
        const val SHARED_URI = "content://org.evoionosp.abstrak.diagnostics/diagnostics/abstrak-diagnostics-20261130-234501.log"
        const val PICKED_URI = "content://com.android.providers.downloads.documents/document/42"
        val ENVIRONMENT =
            AppEnvironment(
                versionName = "0.1.1-play-release",
                versionCode = 101,
                androidRelease = "15",
                apiLevel = 35,
                manufacturer = "Google",
                model = "Pixel 9",
                installer = "com.android.vending",
            )
    }
}
