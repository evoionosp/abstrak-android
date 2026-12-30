package org.evoionosp.abstrak.presentation.ui.image
import org.evoionosp.abstrak.presentation.testing.endsInHyphen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The title a drawn cover carries, as a book without a cover of its own shows it. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class GeneratedCoverTest {
    @Test
    fun `a word too long for the cover's line is hyphenated, not cut where the line ends`() {
        val layout = titleLayout("Metamorphoses")
        assertEquals(2, layout.lineCount)
        assertTrue(layout.endsInHyphen(0))
    }

    @Test
    fun `a title whose words fit breaks between them`() {
        val title = "The Hitchhiker's Guide to the Galaxy"
        val layout = titleLayout(title)
        assertTrue(layout.lineCount > 1)
        (0 until layout.lineCount - 1).forEach { line ->
            assertFalse(layout.endsInHyphen(line))
            assertTrue("line $line ends between words", title[layout.getLineEnd(line) - 1].isWhitespace())
        }
    }

    private fun titleLayout(title: String) = coverTextLayout(title, coverTitlePaint(COVER_WIDTH), coverTextWidth(COVER_WIDTH), maxLines = 6)

    private companion object {
        const val COVER_WIDTH = 600
    }
}
