package org.evoionosp.abstrak.presentation.stats.components

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics

/** What a chart covers over its total, which TalkBack reads as one. */
@Composable
internal fun ChartHeading(
    label: String,
    color: Color,
    modifier: Modifier = Modifier,
    total: @Composable () -> Unit,
) {
    Column(modifier = modifier.semantics(mergeDescendants = true) {}) {
        Text(text = label, style = MaterialTheme.typography.bodyMedium, color = color)
        total()
    }
}
