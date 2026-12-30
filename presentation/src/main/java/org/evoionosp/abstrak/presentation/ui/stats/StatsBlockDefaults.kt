package org.evoionosp.abstrak.presentation.ui.stats

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

/** The stats' cards make one block: close together, with the app's card corners outside and small ones where they meet. */
internal object StatsBlockDefaults {
    val Gap = 4.dp

    /** Inside every card, so its number and its chart start on one line. */
    val CardPadding = 16.dp
    private val Corner = 28.dp
    private val JoinCorner = 8.dp

    fun shape(
        topStart: Boolean = false,
        topEnd: Boolean = false,
        bottomStart: Boolean = false,
        bottomEnd: Boolean = false,
    ): Shape =
        RoundedCornerShape(
            topStart = if (topStart) Corner else JoinCorner,
            topEnd = if (topEnd) Corner else JoinCorner,
            bottomEnd = if (bottomEnd) Corner else JoinCorner,
            bottomStart = if (bottomStart) Corner else JoinCorner,
        )

    @Composable
    @ReadOnlyComposable
    fun cardColor(): Color = MaterialTheme.colorScheme.surfaceContainerHigh
}
