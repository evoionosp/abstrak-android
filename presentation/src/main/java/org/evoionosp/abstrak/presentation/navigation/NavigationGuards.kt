package org.evoionosp.abstrak.presentation.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavHostController
import androidx.navigation.NavOptionsBuilder

/**
 * This callback, dropped unless the destination it was made in is resumed, as `dropUnlessResumed` does for one
 * without a value: a second tap during a transition, or in the same frame, does nothing.
 */
@Composable
internal fun <T> ((T) -> Unit).dropUnlessResumed(): (T) -> Unit {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val callback = this
    return remember(lifecycle, callback) {
        { value -> if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) callback(value) }
    }
}

/** Pops the destination on top, but never the start destination: popping that would leave a blank screen. */
internal fun NavHostController.navigateBack() {
    if (previousBackStackEntry != null) popBackStack()
}

/** For a callback outside the destinations: navigates only while the one on top is resumed. */
internal fun NavHostController.navigateIfResumed(
    route: String,
    builder: NavOptionsBuilder.() -> Unit = {},
) {
    val state = currentBackStackEntry?.lifecycle?.currentState
    if (state == Lifecycle.State.RESUMED) navigate(route, builder)
}
