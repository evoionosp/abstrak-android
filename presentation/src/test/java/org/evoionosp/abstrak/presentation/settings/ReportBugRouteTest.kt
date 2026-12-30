package org.evoionosp.abstrak.presentation.settings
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
import org.evoionosp.abstrak.domain.diagnostics.AppEnvironment
import org.evoionosp.abstrak.domain.diagnostics.DiagnosticsRepository
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.ui.message.LocalSnackbarController
import org.evoionosp.abstrak.presentation.ui.message.SnackbarController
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

    @Test
    fun `the page says what the file holds and offers both actions as buttons`() {
        show()
        composeRule.onNodeWithText(string(R.string.report_bug_intro)).assertExists()
        composeRule.onNodeWithText(string(R.string.report_bug_diagnostics_intro), substring = true).assertExists()
        listOf(R.string.report_bug_share, R.string.report_bug_open_issue).forEach { label ->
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
            object : DiagnosticsRepository {
                override val environment = ENVIRONMENT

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
    fun `share diagnostics waits while the report is written`() {
        composeRule.setContent {
            ReportBugScreen(
                state = ReportBugUiState(isWritingReport = true),
                onBackClick = {},
                onShareDiagnostics = {},
                onOpenIssue = {},
            )
        }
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
        val viewModel = ReportBugViewModel(diagnostics, SnackbarController())
        composeRule.setContent {
            CompositionLocalProvider(
                LocalSnackbarController provides SnackbarController(),
                LocalUriHandler provides uriHandler,
            ) {
                ReportBugRoute(onBackClick = {}, viewModel = viewModel)
            }
        }
        composeRule.waitForIdle()
    }

    private fun uriHandler(open: (String) -> Unit) =
        object : UriHandler {
            override fun openUri(uri: String) = open(uri)
        }

    private fun isButton() = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)

    private fun string(id: Int): String = composeRule.activity.getString(id)

    private class FakeDiagnosticsRepository : DiagnosticsRepository {
        override val environment = ENVIRONMENT

        override suspend fun writeReport(): String = SHARED_URI
    }

    private companion object {
        const val SHARED_URI = "content://org.evoionosp.abstrak.diagnostics/diagnostics/abstrak-diagnostics-20261130-234501.txt"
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
