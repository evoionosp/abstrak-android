package org.evoionosp.abstrak.presentation.settings
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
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
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.ui.event.ObserveAsEvents
import org.evoionosp.abstrak.presentation.ui.link.openIfAble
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
    val shareTitle = stringResource(R.string.report_bug_share)
    ObserveAsEvents(viewModel.events) { event ->
        when (event) {
            is ReportBugEvent.ShareReport -> {
                context.startActivityIfAble(
                    shareReportIntent(event.uri.toUri(), shareTitle),
                )
            }

            is ReportBugEvent.OpenIssue -> {
                uriHandler.openIfAble(event.url)
            }
        }
    }
    ReportBugScreen(
        state = state,
        onBackClick = onBackClick,
        onShareDiagnostics = viewModel::shareDiagnostics,
        onOpenIssue = viewModel::openIssue,
        modifier = modifier,
        miniTrailPadding = miniTrailPadding,
    )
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
