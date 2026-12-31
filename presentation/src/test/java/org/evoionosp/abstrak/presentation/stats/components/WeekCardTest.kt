package org.evoionosp.abstrak.presentation.stats.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathMeasure
import kotlin.math.max
import kotlin.math.min
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class WeekCardTest {
    @Test
    fun `the line goes through each day, and between two days never above or below both`() {
        val points = listOf(47f, 48f, 96f, 37f, 142f, 118f, 35f, 84f).mapIndexed { i, y -> Offset(i * 50f, y) }
        val measure = PathMeasure().apply { setPath(smoothLine(points), forceClosed = false) }
        val drawn = (0..2_000).map { measure.getPosition(measure.length * it / 2_000) }
        drawn.forEach { at ->
            val before = points.last { it.x <= at.x + 0.01f }
            val after = points.first { it.x >= at.x - 0.01f }
            assertTrue("$at", at.y in min(before.y, after.y) - 0.1f..max(before.y, after.y) + 0.1f)
        }
        points.forEach { day -> assertEquals(day.y, drawn.minBy { (it - day).getDistance() }.y, 0.5f) }
    }
}
