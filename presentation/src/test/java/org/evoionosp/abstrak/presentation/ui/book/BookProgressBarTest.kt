package org.evoionosp.abstrak.presentation.ui.book
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class BookProgressBarTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val primary = Color(0xFFD32F2F)
    private val track = Color(0xFF9E9E9E)
    private val background = Color.White

    @Test
    fun `it is Material's thin 4dp bar and reports the book's progress`() {
        show(progress = 0.5f)
        // The bar's own semantics bounds reach 10dp above and below it for accessibility; what holds it is 4dp tall.
        composeRule.onNodeWithTag(HOLDER).assertHeightIsEqualTo(4.dp)
        composeRule
            .onNodeWithTag(BAR)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo(0.5f, 0f..1f)))
    }

    @Test
    fun `the listened part and the rest of the track are split by a gap`() {
        show(progress = 0.5f)
        val row = middleRow()
        assertTrue("listened part", row.isColor(0.25f, primary))
        assertTrue("rest of the track", row.isColor(0.75f, track))
        assertTrue("a gap after the listened part", row.anyColor(0.45f, 0.55f, background))
    }

    @Test
    fun `a stop dot marks the end of the track, and fades when its color does`() {
        show(progress = 0.2f)
        assertTrue("stop dot", middleRow().anyColor(0.985f, 1f, primary))
        stopIndicatorColor = Color.Transparent
        composeRule.waitForIdle()
        assertFalse("no stop dot", middleRow().anyColor(0.985f, 1f, primary))
    }

    private var stopIndicatorColor by mutableStateOf<Color?>(null)

    private fun show(progress: Float) {
        composeRule.setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = primary, surfaceVariant = track)) {
                Surface(color = background) {
                    Box(modifier = Modifier.padding(8.dp).testTag(HOLDER)) {
                        BookProgressBar(
                            progress = progress,
                            stopIndicatorColor = stopIndicatorColor ?: MaterialTheme.colorScheme.primary,
                            modifier = Modifier.width(300.dp).testTag(BAR),
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()
    }

    private fun middleRow(): Row {
        val bitmap = composeRule.onNodeWithTag(HOLDER).captureToImage().asAndroidBitmap()
        return Row(bitmap, bitmap.height / 2)
    }

    private class Row(
        val bitmap: Bitmap,
        val y: Int,
    ) {
        fun isColor(
            fraction: Float,
            color: Color,
        ): Boolean = close(bitmap.getPixel(((bitmap.width - 1) * fraction).toInt(), y), color)

        fun anyColor(
            from: Float,
            to: Float,
            color: Color,
        ): Boolean = (((bitmap.width - 1) * from).toInt()..((bitmap.width - 1) * to).toInt()).any { close(bitmap.getPixel(it, y), color) }

        private fun close(
            pixel: Int,
            color: Color,
        ): Boolean {
            val expected = color.toArgb()
            return listOf(16, 8, 0).all { shift -> abs(((pixel shr shift) and 0xFF) - ((expected shr shift) and 0xFF)) <= 24 }
        }
    }

    private companion object {
        const val BAR = "bar"
        const val HOLDER = "holder"
    }
}
