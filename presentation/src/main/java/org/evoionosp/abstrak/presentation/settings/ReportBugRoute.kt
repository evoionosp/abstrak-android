package org.evoionosp.abstrak.presentation.settings
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.SnackbarDuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.dropUnlessResumed
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.snackbar.SnackbarType
import org.evoionosp.abstrak.presentation.ui.event.ObserveAsEvents
import org.evoionosp.abstrak.presentation.ui.link.openIfAble
import org.evoionosp.abstrak.presentation.ui.message.LocalSnackbarController
import org.evoionosp.abstrak.presentation.ui.message.ShownErrors
import org.evoionosp.abstrak.presentation.ui.message.SnackbarAction
import org.evoionosp.abstrak.presentation.ui.message.SnackbarController
import org.evoionosp.abstrak.presentation.ui.message.SnackbarMessage
import org.evoionosp.abstrak.presentation.ui.message.UiText
import timber.log.Timber

@Composable
fun ReportBugRoute(
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
    miniTrailPadding: Dp = 0.dp,
    viewModel: ReportBugViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val snackbar = LocalSnackbarController.current
    val shareTitle = stringResource(R.string.report_bug_share)
    val reportPlace =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(SAVED_REPORT_TYPE)) { uri ->
            if (uri != null) viewModel.saveDiagnostics(uri.toString())
        }
    ObserveAsEvents(viewModel.events) { event ->
        when (event) {
            is ReportBugEvent.ShareReport -> {
                context.startActivityIfAble(
                    shareReportIntent(event.uri.toUri(), shareTitle),
                )
            }

            is ReportBugEvent.ReportSaved -> {
                snackbar.show(reportSavedMessage { context.openReport(event.uri.toUri(), snackbar) })
            }

            is ReportBugEvent.OpenIssue -> {
                uriHandler.openIfAble(event.url)
            }
        }
    }
    ReportBugScreen(
        state = state,
        onBackClick = onBackClick,
        onSaveDiagnostics =
            dropUnlessResumed {
                try {
                    reportPlace.launch(viewModel.reportFileName())
                } catch (_: ActivityNotFoundException) {
                    ShownErrors.error("NO_FILE_PICKER", "Report a bug")
                    snackbar.error(R.string.report_bug_save_failed)
                }
            },
        onShareDiagnostics = viewModel::shareDiagnostics,
        onOpenIssue = viewModel::openIssue,
        modifier = modifier,
        miniTrailPadding = miniTrailPadding,
    )
}

/** The type a report is saved as. With `text/plain`, Android would end its name in `.log.txt`: it has no type for `.log`. */
internal const val SAVED_REPORT_TYPE = "text/x-log"

private fun reportSavedMessage(onOpen: () -> Unit) =
    SnackbarMessage(
        text = UiText.Resource(R.string.report_bug_saved),
        type = SnackbarType.SUCCESS,
        duration = SnackbarDuration.Long,
        action = SnackbarAction(UiText.Resource(R.string.report_bug_open), onOpen),
    )

/** Opens a report in an app that reads text, and lets only that app read it. */
internal fun openReportIntent(uri: Uri): Intent =
    Intent(Intent.ACTION_VIEW)
        .setDataAndType(uri, "text/plain")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)

private fun Context.openReport(
    uri: Uri,
    snackbar: SnackbarController,
) {
    try {
        applicationContext.startActivity(openReportIntent(uri))
    } catch (_: ActivityNotFoundException) {
        ShownErrors.error("NO_TEXT_VIEWER", "Report a bug")
        snackbar.error(R.string.report_bug_open_failed)
    }
}

/** The share sheet for a report: plain text, which only the app it's shared with may read. */
internal fun shareReportIntent(
    uri: Uri,
    title: CharSequence,
): Intent =
    Intent.createChooser(
        Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
        title,
    )

private fun Context.startActivityIfAble(intent: Intent) {
    try {
        startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        Timber.i("No app takes the diagnostics file")
    }
}
