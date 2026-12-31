package org.evoionosp.abstrak.presentation.settings
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Named
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.evoionosp.abstrak.domain.diagnostics.AppEnvironment
import org.evoionosp.abstrak.domain.diagnostics.DiagnosticsRepository
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.ui.action.InFlightActions
import org.evoionosp.abstrak.presentation.ui.message.ShownErrors
import org.evoionosp.abstrak.presentation.ui.message.SnackbarController

data class ReportBugUiState(
    val isWritingReport: Boolean = false,
)

sealed interface ReportBugEvent {
    /** Share the report found at this content URI. */
    data class ShareReport(
        val uri: String,
    ) : ReportBugEvent

    /** Say the report is saved, and offer to open the device's copy, found at this content URI. */
    data class ReportSaved(
        val uri: String,
    ) : ReportBugEvent

    data class OpenIssue(
        val url: String,
    ) : ReportBugEvent
}

@HiltViewModel
class ReportBugViewModel
    @Inject
    constructor(
        private val diagnostics: DiagnosticsRepository,
        private val snackbar: SnackbarController,
        @param:Named("application_scope") private val applicationScope: CoroutineScope,
        @param:Named("main") private val mainDispatcher: CoroutineDispatcher,
    ) : ViewModel() {
        private val actions = InFlightActions<Work>(viewModelScope)
        val uiState: StateFlow<ReportBugUiState> =
            actions.running
                .map { ReportBugUiState(isWritingReport = Work.WRITE_REPORT in it) }
                .stateIn(viewModelScope, SharingStarted.Eagerly, ReportBugUiState())
        private val _events = Channel<ReportBugEvent>(Channel.BUFFERED)

        /** Waits for the page to collect it, so a share the user asked for isn't lost. */
        val events: Flow<ReportBugEvent> = _events.receiveAsFlow()

        fun shareDiagnostics() {
            actions.launch(Work.WRITE_REPORT) {
                val uri = diagnostics.writeReport()
                if (uri == null) {
                    ShownErrors.error("NOT_WRITTEN", "Report a bug")
                    snackbar.error(R.string.report_bug_share_failed)
                } else {
                    _events.send(ReportBugEvent.ShareReport(uri))
                }
            }
        }

        /** The name to suggest as the user picks where to save the report. */
        fun reportFileName(): String = diagnostics.reportFileName()

        /** Saves the report to the document the user picked, [uri], even if they leave the page meanwhile. */
        fun saveDiagnostics(uri: String) {
            actions.track(Work.WRITE_REPORT) {
                applicationScope.launch(mainDispatcher) {
                    val report = diagnostics.saveReport(uri)
                    if (report == null) {
                        ShownErrors.error("NOT_SAVED", "Report a bug")
                        snackbar.error(R.string.report_bug_save_failed)
                    } else {
                        _events.send(ReportBugEvent.ReportSaved(report))
                    }
                }
            }
        }

        fun openIssue() {
            _events.trySend(ReportBugEvent.OpenIssue(newIssueUrl(diagnostics.environment)))
        }

        private enum class Work {
            WRITE_REPORT,
        }
    }

internal const val NEW_ISSUE_URL = "https://github.com/evoionosp/abstrak-android/issues/new"

/** The bug report form, with its build and device fields filled in; nothing from the log goes in the URL. */
internal fun newIssueUrl(environment: AppEnvironment): String =
    listOf(
        "template" to "bug_report.yml",
        "app-version" to environment.appVersion,
        "android-version" to environment.androidVersion,
        "device" to environment.device,
    ).joinToString(separator = "&", prefix = "$NEW_ISSUE_URL?") { (field, value) ->
        "$field=${URLEncoder.encode(value, Charsets.UTF_8.name())}"
    }
