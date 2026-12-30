package org.evoionosp.abstrak.presentation.designsystem.component.list
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember

/**
 * Keeps a keyed lazy list at its start when another item comes first ([firstKey], the first item's key, changes), as a
 * book moving to the front of a shelf does: a keyed list keeps showing the item it showed first, which would leave the
 * new first item before the start, out of view. A list scrolled away from its start keeps its place.
 */
@Composable
fun KeepFirstItemInView(
    state: LazyListState,
    firstKey: Any?,
) {
    val shown = remember(state) { FirstItem(firstKey) }
    SideEffect {
        if (shown.key == firstKey) return@SideEffect
        shown.key = firstKey
        // read before the list lays out the change: where it was
        if (state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset == 0) state.requestScrollToItem(0)
    }
}

private class FirstItem(
    var key: Any?,
)
