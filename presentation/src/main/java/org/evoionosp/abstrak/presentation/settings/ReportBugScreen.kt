package org.evoionosp.abstrak.presentation.settings
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.header.CollapsingTitleScaffold
import org.evoionosp.abstrak.presentation.designsystem.component.list.AbstrakListItem
import org.evoionosp.abstrak.presentation.designsystem.component.list.AbstrakListItemDefaults
import org.evoionosp.abstrak.presentation.designsystem.component.list.GroupDivider
import org.evoionosp.abstrak.presentation.designsystem.component.list.ListGroup

@Composable
fun ReportBugScreen(
    state: ReportBugUiState,
    onBackClick: () -> Unit,
    onSaveDiagnostics: () -> Unit,
    onShareDiagnostics: () -> Unit,
    onOpenIssue: () -> Unit,
    modifier: Modifier = Modifier,
    miniTrailPadding: Dp = 0.dp,
) {
    CollapsingTitleScaffold(
        title = stringResource(R.string.preferences_report_bug),
        onBack = onBackClick,
        modifier = modifier,
        miniTrailPadding = miniTrailPadding,
    ) {
        item {
            SettingsIntro(text = stringResource(R.string.report_bug_intro))
        }
        item {
            SettingsIntro(text = diagnosticsIntro())
        }
        item {
            ListGroup(title = null) {
                ReportBugAction(
                    icon = Icons.Rounded.SaveAlt,
                    headline = stringResource(R.string.report_bug_save),
                    supporting = stringResource(R.string.report_bug_save_summary),
                    enabled = !state.isWritingReport,
                    onClick = onSaveDiagnostics,
                )
                GroupDivider()
                ReportBugAction(
                    icon = Icons.Rounded.Share,
                    headline = stringResource(R.string.report_bug_share),
                    supporting = stringResource(R.string.report_bug_share_summary),
                    enabled = !state.isWritingReport,
                    onClick = onShareDiagnostics,
                )
                GroupDivider()
                ReportBugAction(
                    icon = Icons.AutoMirrored.Rounded.OpenInNew,
                    headline = stringResource(R.string.report_bug_open_issue),
                    supporting = stringResource(R.string.report_bug_open_issue_summary),
                    onClick = onOpenIssue,
                )
            }
        }
    }
}

@Composable
private fun ReportBugAction(
    icon: ImageVector,
    headline: String,
    supporting: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
) {
    val disabledColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
    AbstrakListItem(
        headline = headline,
        supporting = supporting,
        modifier = Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        leading = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (enabled) MaterialTheme.colorScheme.primary else disabledColor,
            )
        },
        colors =
            if (enabled) {
                AbstrakListItemDefaults.colors()
            } else {
                AbstrakListItemDefaults.colors(headlineColor = disabledColor, supportingColor = disabledColor)
            },
    )
}

@Composable
private fun diagnosticsIntro(): AnnotatedString {
    val contents = stringResource(R.string.report_bug_diagnostics_intro)
    val privacy = stringResource(R.string.report_bug_diagnostics_privacy)
    return remember(contents, privacy) {
        buildAnnotatedString {
            append(contents)
            append("\n\n")
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(privacy) }
        }
    }
}
