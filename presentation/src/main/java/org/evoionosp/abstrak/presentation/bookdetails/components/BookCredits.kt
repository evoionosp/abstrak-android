package org.evoionosp.abstrak.presentation.bookdetails.components

import android.os.Build
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.HistoryEdu
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ScrollAxisRange
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.horizontalScrollAxisRange
import androidx.compose.ui.semantics.scrollBy
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.ui.clipboard.appConfirmsCopy
import org.evoionosp.abstrak.presentation.ui.clipboard.copyOnLongPress
import org.evoionosp.abstrak.presentation.ui.clipboard.rememberCopyToClipboard

/** Authors and narrators, a line each; TalkBack reads each line as one, can scroll it and copy each name. */
@Composable
internal fun BookCredits(
    authors: List<String>,
    narrators: List<String>,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = 20.dp),
    confirmsCopy: Boolean = appConfirmsCopy(Build.VERSION.SDK_INT),
) {
    if (authors.isEmpty() && narrators.isEmpty()) return
    val copy = rememberCopyToClipboard(confirmsCopy)
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(BookCreditsDefaults.LineSpacing),
    ) {
        if (authors.isNotEmpty()) {
            CreditLine(
                icon = Icons.Rounded.HistoryEdu,
                description = stringResource(R.string.book_details_authored_by),
                names = authors,
                contentPadding = contentPadding,
                copy = copy,
            )
        }
        if (narrators.isNotEmpty()) {
            CreditLine(
                icon = Icons.Rounded.RecordVoiceOver,
                description = stringResource(R.string.book_details_narrated_by),
                names = narrators,
                contentPadding = contentPadding,
                copy = copy,
            )
        }
    }
}

@Composable
private fun CreditLine(
    icon: ImageVector,
    description: String,
    names: List<String>,
    contentPadding: PaddingValues,
    copy: (String) -> Unit,
) {
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val layoutDirection = LocalLayoutDirection.current
    val copyActions =
        names.map { name ->
            CustomAccessibilityAction(stringResource(R.string.book_details_copy_credit, name)) {
                copy(name)
                true
            }
        }
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                // one node for TalkBack, which only scrolls the node it's on: the line takes its names' scrolling
                .semantics(mergeDescendants = true) {
                    horizontalScrollAxisRange =
                        ScrollAxisRange(value = { scroll.value.toFloat() }, maxValue = { scroll.maxValue.toFloat() })
                    scrollBy { x, _ ->
                        scope.launch { scroll.animateScrollBy(x) }
                        true
                    }
                    // copying any one name, without splitting the line into a stop for each
                    customActions = copyActions
                }.padding(start = contentPadding.calculateStartPadding(layoutDirection)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CreditIcon(icon = icon, description = description)
        Row(
            modifier =
                Modifier
                    .weight(1f)
                    .horizontalScroll(scroll)
                    .padding(
                        start = BookCreditsDefaults.IconSpacing,
                        end = contentPadding.calculateEndPadding(layoutDirection),
                    ),
            horizontalArrangement = Arrangement.spacedBy(BookCreditsDefaults.PillSpacing),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            names.forEach { name -> InfoChip(label = name, modifier = Modifier.copyOnLongPress(name, copy)) }
        }
    }
}

/** Its own long press shows the tooltip: Material's would make the icon a TalkBack stop and split the line. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CreditIcon(
    icon: ImageVector,
    description: String,
) {
    val tooltip = rememberTooltipState()
    val scope = rememberCoroutineScope()
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip = { PlainTooltip { Text(text = description) } },
        state = tooltip,
        enableUserInput = false,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = MaterialTheme.colorScheme.primary,
            modifier =
                Modifier
                    .size(BookCreditsDefaults.IconSize)
                    // a pointer input, which TalkBack doesn't see; touches are taken from 48dp around it
                    .pointerInput(tooltip) {
                        detectTapGestures(onLongPress = { scope.launch { tooltip.show() } })
                    },
        )
    }
}

internal object BookCreditsDefaults {
    val IconSize = 24.dp

    /** Between a line's icon and its first name; names scrolled back slide under it to the icon. */
    val IconSpacing = 12.dp

    val PillSpacing = 8.dp
    val LineSpacing = 8.dp
}
