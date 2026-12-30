package org.evoionosp.abstrak.presentation.ui.catalog

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import org.evoionosp.abstrak.presentation.designsystem.theme.AbstrakTheme
import org.evoionosp.abstrak.presentation.designsystem.theme.ThemePreference
import org.evoionosp.abstrak.presentation.ui.sync.LibrarySyncLabel
import org.evoionosp.abstrak.presentation.ui.sync.LibrarySyncStatusModel
import org.evoionosp.abstrak.presentation.ui.sync.LibrarySyncTone
import org.evoionosp.abstrak.presentation.ui.sync.containerColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ProfileButtonTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()
    private var sync by mutableStateOf<LibrarySyncStatusModel?>(SYNCED)
    private var badgeColor = Color.Unspecified
    private var clicks = 0

    @Test
    fun `the library's sync is a badge on its corner, with the page in between, and nothing while unknown`() {
        show(LayoutDirection.Ltr)
        assertBadge(toEnd = 1)
        sync = null
        composeRule.waitForIdle()
        // the button is whole again, and nothing runs past its edge
        assertNotEquals(Page, pixels().at(RING, toEnd = 1))
        assertEquals(Page, pixels().at(BADGE, toEnd = 1))
    }

    @Test
    fun `right to left, the badge is on the other corner`() {
        show(LayoutDirection.Rtl)
        assertBadge(toEnd = -1)
    }

    @Test
    fun `a tap on the badge's far side is a tap on the button`() {
        show(LayoutDirection.Ltr)
        button().performTouchInput { click(Offset(width - 2.dp.toPx(), height - 2.dp.toPx())) }
        assertEquals(1, clicks)
    }

    @Test
    fun `it reads the sync as its state, and none while unknown`() {
        show(LayoutDirection.Ltr)
        button().assert(hasStateDescription("Library sync: Synced 3 hours ago"))
        sync = null
        button().assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.StateDescription))
    }

    private fun assertBadge(toEnd: Int) {
        val pixels = pixels()
        assertNotEquals("The button", Page, pixels.at(BUTTON, toEnd))
        assertEquals("The ring", Page, pixels.at(RING, toEnd))
        assertEquals("The badge", badgeColor, pixels.at(BADGE, toEnd))
    }

    /** The color [fromMiddle] dp from the button's middle, both across and down. */
    private fun PixelMap.at(
        fromMiddle: Float,
        toEnd: Int,
    ): Color {
        val bounds = button().getUnclippedBoundsInRoot()
        val x = (bounds.left + bounds.right).value / 2 + fromMiddle * toEnd
        val y = (bounds.top + bounds.bottom).value / 2 + fromMiddle
        return this[(x * DENSITY).toInt(), (y * DENSITY).toInt()]
    }

    private fun pixels() = composeRule.onNodeWithTag(PAGE).captureToImage().toPixelMap()

    private fun button() = composeRule.onNodeWithContentDescription("Profile")

    private fun show(direction: LayoutDirection) {
        composeRule.setContent {
            AbstrakTheme(themePreference = ThemePreference.LIGHT, animateColors = false) {
                badgeColor = LibrarySyncTone.RECENT.containerColors().first
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    Box(
                        modifier =
                            Modifier
                                .testTag(PAGE)
                                .size(100.dp)
                                .background(Page)
                                .padding(16.dp),
                    ) {
                        ProfileButton(sync = sync, onClick = { clicks++ })
                    }
                }
            }
        }
        composeRule.waitForIdle()
    }

    private companion object {
        const val PAGE = "page"
        const val DENSITY = 3f

        // the badge's middle is 19 dp across and down from the button's, its edge 12 dp from there and the ring's 14
        const val BUTTON = 6f
        const val RING = 9.8f
        const val BADGE = 26.8f
        val Page = Color.Magenta
        val SYNCED = LibrarySyncStatusModel(LibrarySyncTone.RECENT, LibrarySyncLabel.HoursAgo(3))
    }
}
