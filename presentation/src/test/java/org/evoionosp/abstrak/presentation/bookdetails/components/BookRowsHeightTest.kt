package org.evoionosp.abstrak.presentation.bookdetails.components
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookChapter
import org.evoionosp.abstrak.presentation.bookdetails.BookDetailsUiState
import org.evoionosp.abstrak.presentation.bookdetails.BookInfo
import org.evoionosp.abstrak.presentation.bookdetails.DetailsState
import org.evoionosp.abstrak.presentation.testing.assertSteadyWhileScrolling
import org.evoionosp.abstrak.presentation.testing.isHorizontallyScrollable
import org.evoionosp.abstrak.presentation.ui.message.LocalSnackbarController
import org.evoionosp.abstrak.presentation.ui.message.SnackbarController
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Book Details' chips and credits keep their height as they scroll: each row measures all it holds. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BookRowsHeightTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `the chips and credits keep their height as they scroll`() = assertRowsSteady(fontScale = 1f)

    @Test
    fun `the chips and credits keep their height as they scroll, at twice the font size`() = assertRowsSteady(fontScale = 2f)

    private fun assertRowsSteady(fontScale: Float) {
        composeRule.setContent {
            CompositionLocalProvider(
                LocalSnackbarController provides SnackbarController(),
                LocalDensity provides Density(LocalDensity.current.density, fontScale = fontScale),
            ) {
                Column {
                    BookInfoChips(state = STATE, onChaptersClick = {}, onBookmarksClick = {})
                    Text(BELOW_CHIPS)
                    BookCredits(authors = listOf("Aesop"), narrators = NARRATORS)
                    Text(BELOW_CREDITS)
                }
            }
        }
        // in order: the chips, the authors' line, the narrators' line
        val row = { index: Int -> composeRule.onAllNodes(isHorizontallyScrollable)[index] }
        composeRule.assertSteadyWhileScrolling(row = { row(0) }, next = { composeRule.onNodeWithText(BELOW_CHIPS) })
        composeRule.assertSteadyWhileScrolling(row = { row(2) }, next = { composeRule.onNodeWithText(BELOW_CREDITS) })
    }

    private companion object {
        const val BELOW_CHIPS = "Below the chips"
        const val BELOW_CREDITS = "Below the credits"
        val NARRATORS =
            listOf("Kim Braun", "Marian Brown", "Mike Phillips", "rk", "Paul Harvey", "fenchurch", "Christine Dewar")
        val STATE =
            BookDetailsUiState(
                details = DetailsState.LOADED,
                audiobook = Audiobook("book-1", "lib-1", "Aesop's Fables", "Aesop", "", null, 2_000L),
                info =
                    BookInfo(
                        genres = listOf("Children's Fiction"),
                        publishedYear = "1912",
                        language = "English",
                        sizeBytes = 32_400_000L,
                    ),
                chapters = (0 until 25).map { AudiobookChapter("Fable ${it + 1}", it * 80L, (it + 1) * 80L) },
                totalSeconds = 2_000.0,
            )
    }
}
