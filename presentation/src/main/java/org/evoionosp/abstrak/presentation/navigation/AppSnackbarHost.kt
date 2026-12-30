package org.evoionosp.abstrak.presentation.navigation
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import org.evoionosp.abstrak.presentation.designsystem.component.snackbar.AbstrakSnackbar
import org.evoionosp.abstrak.presentation.ui.nowplaying.miniPlayerPanePadding

/** The app's snackbars, [bottomInset] above the bottom of the screen: in the mini player's pane while they're over it. */
@Composable
internal fun AppSnackbarHost(
    hostState: SnackbarHostState,
    bottomInset: Dp,
    overMiniPlayer: Boolean,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        SnackbarHost(
            hostState = hostState,
            modifier =
                Modifier
                    .padding(if (overMiniPlayer) miniPlayerPanePadding(maxWidth) else PaddingValues())
                    .padding(bottom = bottomInset),
            snackbar = { AbstrakSnackbar(it) },
        )
    }
}
