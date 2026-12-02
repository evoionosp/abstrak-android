package org.evoionosp.abstrak.presentation.designsystem.component.text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density

/**
 * Draws [content]'s text at the size the 100 % text setting gives it. Only for text that stands in for an icon (a skip
 * button's seconds, the player's sleep and speed), which keeps its size at every text size, as icons do; TalkBack still
 * reads it. Labels and text to read always follow the text size.
 */
@Composable
fun ProvideDefaultFontScale(content: @Composable () -> Unit) {
    val density = LocalDensity.current.density
    val defaultScale = remember(density) { Density(density, fontScale = 1f) }
    CompositionLocalProvider(LocalDensity provides defaultScale, content = content)
}
