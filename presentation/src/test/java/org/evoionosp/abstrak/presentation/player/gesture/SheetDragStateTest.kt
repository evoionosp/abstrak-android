package org.evoionosp.abstrak.presentation.player.gesture
import androidx.compose.runtime.BroadcastFrameClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SheetDragStateTest {
    @Test
    fun `decisive drag up expands even from a low fraction`() {
        assertEquals(
            SheetTarget.EXPANDED,
            resolveSheetTarget(
                startFraction = 0.1f,
                endFraction = 0.3f,
                velocityYPxPerS = 0f,
            ),
        )
    }

    @Test
    fun `decisive drag down collapses even from a high fraction`() {
        assertEquals(
            SheetTarget.COLLAPSED,
            resolveSheetTarget(
                startFraction = 0.9f,
                endFraction = 0.7f,
                velocityYPxPerS = 0f,
            ),
        )
    }

    @Test
    fun `fling up expands when the drag was indecisive`() {
        assertEquals(
            SheetTarget.EXPANDED,
            resolveSheetTarget(
                startFraction = 0.4f,
                endFraction = 0.45f,
                velocityYPxPerS = -1000f,
            ),
        )
    }

    @Test
    fun `fling down collapses when the drag was indecisive`() {
        assertEquals(
            SheetTarget.COLLAPSED,
            resolveSheetTarget(
                startFraction = 0.6f,
                endFraction = 0.55f,
                velocityYPxPerS = 1000f,
            ),
        )
    }

    @Test
    fun `slow release falls back to the nearest anchor`() {
        assertEquals(
            SheetTarget.EXPANDED,
            resolveSheetTarget(
                startFraction = 0.6f,
                endFraction = 0.65f,
                velocityYPxPerS = 0f,
            ),
        )
        assertEquals(
            SheetTarget.COLLAPSED,
            resolveSheetTarget(
                startFraction = 0.4f,
                endFraction = 0.35f,
                velocityYPxPerS = 0f,
            ),
        )
    }

    @Test
    fun `exactly halfway collapses`() {
        assertEquals(
            SheetTarget.COLLAPSED,
            resolveSheetTarget(
                startFraction = 0.5f,
                endFraction = 0.5f,
                velocityYPxPerS = 0f,
            ),
        )
    }

    @Test
    fun `fling overrides a decisive drag in the other direction`() {
        assertEquals(
            SheetTarget.COLLAPSED,
            resolveSheetTarget(
                startFraction = 0f,
                endFraction = 0.4f,
                velocityYPxPerS = 1000f,
            ),
        )
    }

    @Test
    fun `mini bar cannot be dragged below the collapsed anchor`() {
        val state = SheetDragState(CoroutineScope(Dispatchers.Unconfined), {}, {})
        state.onTravelKnown(1000f)
        assertEquals(0f, state.expansionFraction, 0f)
        state.dragBy(500f)
        assertEquals(0f, state.expansionFraction, 0f)
    }

    @Test
    fun `drags move the sheet exactly as far as the finger`() {
        val state = SheetDragState(CoroutineScope(Dispatchers.Unconfined), {}, {})
        state.onTravelKnown(1000f)
        assertEquals(-400f, state.dragBy(-400f), 0.001f)
        assertEquals(0.4f, state.expansionFraction, 0.0001f)
        state.dragBy(200f)
        assertEquals(0.2f, state.expansionFraction, 0.0001f)
    }

    @Test
    fun `expanded sheet keeps top rubber-band overshoot`() {
        val state = SheetDragState(CoroutineScope(Dispatchers.Unconfined), {}, {})
        state.onTravelKnown(1000f)
        state.dragBy(-2000f)
        assertEquals(1f, state.expansionFraction, 0f)
        assertEquals(80f, state.overshootPx, 0.01f)
    }

    @Test
    fun `travel change keeps the sheet where it is`() {
        val state = SheetDragState(CoroutineScope(Dispatchers.Unconfined), {}, {})
        state.onTravelKnown(1000f)
        state.dragBy(-400f)
        state.onTravelKnown(500f)
        assertEquals(0.4f, state.expansionFraction, 0.0001f)
    }

    @Test
    fun `a drag let go far enough goes all the way open, and a short one back down`() =
        settling { sheet ->
            sheet.dragBy(-300f)
            sheet.onDragEnd(velocityYPxPerS = 0f)
            settle()
            assertEquals(1f, sheet.expansionFraction, 0f)
            assertEquals(listOf(SheetTarget.EXPANDED), settled)
            sheet.dragBy(400f)
            sheet.onDragCancel()
            settle()
            assertEquals(0f, sheet.expansionFraction, 0f)
            assertEquals(listOf(SheetTarget.EXPANDED, SheetTarget.COLLAPSED), settled)
        }

    @Test
    fun `a flick opens it however short, moving on at its speed`() =
        settling { sheet ->
            sheet.dragBy(-20f)
            sheet.onDragEnd(velocityYPxPerS = -3_000f)
            advanceTimeBy(50L)
            val flicked = sheet.expansionFraction
            settle()
            assertEquals(1f, sheet.expansionFraction, 0f)
            val tapped = sheetOf(1_000f)
            tapped.dragBy(-20f)
            tapped.expand()
            advanceTimeBy(50L)
            assertTrue("$flicked after a flick, ${tapped.expansionFraction} after a tap", flicked > tapped.expansionFraction)
        }

    @Test
    fun `a finger put down as it settles takes it over`() =
        settling { sheet ->
            sheet.dragBy(-300f)
            sheet.onDragEnd(velocityYPxPerS = 0f)
            advanceTimeBy(50L)
            sheet.dragBy(10f)
            val held = sheet.expansionFraction
            settle()
            assertEquals(held, sheet.expansionFraction, 0f)
            assertEquals(emptyList<SheetTarget>(), settled)
        }

    @Test
    fun `opened or closed without a drag, it moves once it knows how far it goes`() =
        settling { sheet ->
            val unmeasured = sheetOf(travelPx = 0f)
            unmeasured.expand()
            settle()
            assertEquals(0f, unmeasured.expansionFraction, 0f)
            unmeasured.collapse()
            settle()
            assertEquals(emptyList<SheetTarget>(), settled)
            sheet.expand()
            settle()
            assertEquals(1f, sheet.expansionFraction, 0f)
            sheet.collapse()
            settle()
            assertEquals(0f, sheet.expansionFraction, 0f)
            assertEquals(listOf(SheetTarget.COLLAPSED), settled)
        }

    private val settled = mutableListOf<SheetTarget>()

    private val frames = BroadcastFrameClock()

    /** Runs [test] with a sheet that has 1,000 px to go, over frames 16 ms apart. */
    private fun settling(test: suspend TestScope.(SheetDragState) -> Unit) =
        runTest {
            backgroundScope.launch {
                while (true) {
                    delay(16L)
                    frames.sendFrame(currentTime * NANOS_PER_MILLI)
                }
            }
            test(sheetOf(1_000f))
        }

    private fun TestScope.settle() = advanceTimeBy(2_000L)

    private fun TestScope.sheetOf(travelPx: Float): SheetDragState =
        SheetDragState(
            scope = CoroutineScope(coroutineContext + frames),
            onCollapsed = { settled += SheetTarget.COLLAPSED },
            onExpanded = { settled += SheetTarget.EXPANDED },
        ).also { it.onTravelKnown(travelPx) }

    private companion object {
        const val NANOS_PER_MILLI = 1_000_000L
    }
}
