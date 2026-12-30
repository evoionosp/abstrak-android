package org.evoionosp.abstrak.presentation.designsystem.component.button
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/**
 * A dialog's or a sheet's buttons: [secondaryButton] before [mainButton] on one line while both fit, and each on a
 * line of its own when they don't (large text, a narrow window), [mainButton] on top, so no label is ever squashed.
 * Place it at the end of its container.
 */
@Composable
fun DialogButtons(
    mainButton: @Composable () -> Unit,
    secondaryButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    spacing: Dp = DialogButtonsDefaults.Spacing,
) {
    val layoutDirection = LocalLayoutDirection.current
    Box(modifier = modifier) {
        // laid out from the end, so the main button leads its line and tops the stack
        CompositionLocalProvider(LocalLayoutDirection provides layoutDirection.flipped()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(spacing)) {
                CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
                    mainButton()
                    secondaryButton()
                }
            }
        }
    }
}

object DialogButtonsDefaults {
    val Spacing = 8.dp
}

private fun LayoutDirection.flipped(): LayoutDirection =
    when (this) {
        LayoutDirection.Ltr -> LayoutDirection.Rtl
        LayoutDirection.Rtl -> LayoutDirection.Ltr
    }
