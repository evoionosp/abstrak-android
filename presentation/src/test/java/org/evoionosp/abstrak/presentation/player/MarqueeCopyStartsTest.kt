package org.evoionosp.abstrak.presentation.player
import androidx.compose.ui.unit.LayoutDirection
import org.junit.Assert.assertEquals
import org.junit.Test

class MarqueeCopyStartsTest {
    @Test
    fun `left to right, the line moves off to the left and its start comes back from the right`() {
        assertEquals(0f to 448f, marqueeCopyStarts(0f, DISTANCE, LINE, CONTAINER, LayoutDirection.Ltr))
        assertEquals(-100f to 348f, marqueeCopyStarts(100f, DISTANCE, LINE, CONTAINER, LayoutDirection.Ltr))
        assertEquals(-448f to 0f, marqueeCopyStarts(DISTANCE, DISTANCE, LINE, CONTAINER, LayoutDirection.Ltr))
    }

    @Test
    fun `right to left, the line starts at the right edge and moves off to the right`() {
        assertEquals(-200f to -648f, marqueeCopyStarts(0f, DISTANCE, LINE, CONTAINER, LayoutDirection.Rtl))
        assertEquals(248f to -200f, marqueeCopyStarts(DISTANCE, DISTANCE, LINE, CONTAINER, LayoutDirection.Rtl))
    }

    private companion object {
        const val LINE = 400f
        const val DISTANCE = 448f
        const val CONTAINER = 200f
    }
}
