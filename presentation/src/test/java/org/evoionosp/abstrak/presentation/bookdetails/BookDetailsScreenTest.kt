package org.evoionosp.abstrak.presentation.bookdetails
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.theme.AbstrakTheme
import org.evoionosp.abstrak.presentation.designsystem.theme.ThemePreference
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class BookDetailsScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `while the book loads, an Expressive loading indicator four times the pull to refresh one sits in the middle`() {
        composeRule.setContent {
            AbstrakTheme(themePreference = ThemePreference.LIGHT) {
                BookDetailsScreen(state = BookDetailsUiState(), onBackClick = {}, onAction = {})
            }
        }
        val indicator = composeRule.onNodeWithContentDescription(composeRule.activity.getString(R.string.loading))
        indicator
            .assertWidthIsEqualTo(192.dp)
            .assertHeightIsEqualTo(192.dp)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo.Indeterminate))
        val bounds = indicator.getUnclippedBoundsInRoot()
        val root = composeRule.onRoot().getUnclippedBoundsInRoot()
        assertEquals(((root.left + root.right) / 2).value, ((bounds.left + bounds.right) / 2).value, 1f)
        assertEquals(((root.top + root.bottom) / 2).value, ((bounds.top + bounds.bottom) / 2).value, 32f)
    }
}
