package org.evoionosp.abstrak.presentation.ui.message
import android.content.res.Resources
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SnackbarVisuals
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalResources
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.evoionosp.abstrak.presentation.designsystem.component.snackbar.AbstrakSnackbarVisuals

@Composable
fun ShowSnackbarMessages(
    controller: SnackbarController,
    hostState: SnackbarHostState,
) {
    val resources = LocalResources.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(controller, hostState, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            controller.whileOnScreen {
                launch { controller.clears.drop(1).collect { hostState.currentSnackbarData?.dismiss() } }
                controller.messages.collectLatest { message -> hostState.showMessage(message, resources) }
            }
        }
    }
}

suspend fun SnackbarHostState.showMessage(
    message: SnackbarMessage,
    resources: Resources,
) {
    val withdrawn = message.withdrawn
    if (withdrawn?.first() == true) return
    val visuals =
        AbstrakSnackbarVisuals(
            message = message.text.resolve(resources),
            type = message.type,
            duration = message.duration,
            actionLabel = message.action?.label?.resolve(resources),
        )
    val result = if (withdrawn == null) showSnackbar(visuals) else showUnlessWithdrawn(visuals, withdrawn)
    if (result == SnackbarResult.ActionPerformed) message.action?.onAction?.invoke()
}

/** Shows [visuals] until they're dismissed, or [withdrawn] says they're no longer worth showing: null then. */
private suspend fun SnackbarHostState.showUnlessWithdrawn(
    visuals: SnackbarVisuals,
    withdrawn: Flow<Boolean>,
): SnackbarResult? =
    coroutineScope {
        val showing = async { showSnackbar(visuals) }
        val withdrawal =
            launch {
                withdrawn.first { it }
                showing.cancel()
            }
        try {
            showing.await()
        } catch (e: CancellationException) {
            // the withdrawal dismissed it; any other cancellation goes on
            ensureActive()
            null
        } finally {
            withdrawal.cancel()
        }
    }
