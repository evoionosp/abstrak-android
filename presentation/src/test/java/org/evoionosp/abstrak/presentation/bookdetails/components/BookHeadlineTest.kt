package org.evoionosp.abstrak.presentation.bookdetails.components
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import org.evoionosp.abstrak.domain.testing.testAudiobook
import org.evoionosp.abstrak.presentation.bookdetails.BookInfo
import org.evoionosp.abstrak.presentation.testing.assertBreaksBetweenWords
import org.evoionosp.abstrak.presentation.testing.endsInHyphen
import org.evoionosp.abstrak.presentation.testing.textLayout
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Book Details' title and subtitle at twice the text size: lines break between words, a word too long hyphenated. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi", fontScale = 2f)
class BookHeadlineTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `the title and subtitle break between words, hyphenating only a word too long for a line`() {
        composeRule.setContent {
            BookHeadline(
                audiobook = testAudiobook().copy(title = TITLE),
                info = BookInfo(subtitle = SUBTITLE),
                modifier = Modifier.padding(horizontal = 24.dp),
            )
        }
        val title = composeRule.onNodeWithText(TITLE).textLayout()
        assertTrue("the title takes more than a line", title.lineCount > 1)
        assertTrue("$TITLE's first word, wider than the page, is hyphenated", title.endsInHyphen(0))
        assertBreaksBetweenWords("The title", title)
        assertBreaksBetweenWords("The subtitle", composeRule.onNodeWithText(SUBTITLE).textLayout())
    }

    private companion object {
        const val TITLE = "Supercalifragilisticexpialidocious and Other Songs"
        const val SUBTITLE = "A Translation into English Verse, with Introductions and Commentaries"
    }
}
