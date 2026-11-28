package org.evoionosp.abstrak.presentation.designsystem.component.sheet

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp

/**
 * A modal sheet on the screen's own surface color, opened all the way: Now Playing's sheets and
 * a book's chapters and bookmarks, so a sheet looks the same wherever it opens, in the cover's
 * colors where the screen uses them.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SurfaceBottomSheet(
    onDismiss: () -> Unit,
    title: String,
    contentPadding: PaddingValues = AbstrakBottomSheetDefaults.ContentPadding,
    titlePadding: PaddingValues = PaddingValues(0.dp),
    verticalArrangement: Arrangement.Vertical = Arrangement.spacedBy(24.dp),
    horizontalAlignment: Alignment.Horizontal = Alignment.CenterHorizontally,
    content: @Composable ColumnScope.() -> Unit,
) {
    AbstrakBottomSheet(
        onDismiss = onDismiss,
        title = title,
        skipPartiallyExpanded = true,
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        dragHandle = {
            BottomSheetDefaults.DragHandle(color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f))
        },
        contentPadding = contentPadding,
        titlePadding = titlePadding,
        verticalArrangement = verticalArrangement,
        horizontalAlignment = horizontalAlignment,
        content = content,
    )
}
