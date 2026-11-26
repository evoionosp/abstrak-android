package org.evoionosp.abstrak.presentation.settings
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import org.evoionosp.abstrak.domain.settings.AppIcon
import org.evoionosp.abstrak.domain.settings.AppIconPalette
import org.evoionosp.abstrak.domain.settings.AppIconVariant
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.theme.ColorPalette
import org.evoionosp.abstrak.presentation.designsystem.theme.ContrastLevel
import org.evoionosp.abstrak.presentation.designsystem.theme.ThemePreference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "h1000dp")
class AppearanceSettingsScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `moonless night is a switch in the app theme group, off by default`() {
        val actions = mutableListOf<AppearanceAction>()
        show(SettingsUiState(themePreference = ThemePreference.DARK), onAction = { actions += it })
        moonlessNight().assertIsOff().assertIsEnabled()
        composeRule.onNode(hasText(string(R.string.theme_moonless_night_desc))).assertExists()
        moonlessNight().performClick()
        assertEquals(listOf(AppearanceAction.MoonlessNightChange(true)), actions)
    }

    @Test
    fun `moonless night is disabled under the light theme, which it doesn't change`() {
        show(SettingsUiState(themePreference = ThemePreference.LIGHT))
        moonlessNight().assertIsNotEnabled()
    }

    @Test
    fun `moonless night stays available when the theme follows the system`() {
        show(SettingsUiState(themePreference = ThemePreference.SYSTEM))
        moonlessNight().assertIsEnabled()
    }

    @Test
    @Config(qualifiers = "h2400dp")
    fun `the app icon group follows color, showing the selected icon`() {
        show(SettingsUiState(appIcon = AppIcon.ISLAND_LIGHT))
        assertTrue(topOf(R.string.preferences_app_icon) > topOf(R.string.preferences_color))
        variant(R.string.app_icon_light).assertIsSelected()
        variant(R.string.app_icon_dark).assertIsNotSelected()
        palette(R.string.app_icon_island).assertIsSelected()
        palette(R.string.app_icon_forest).assertIsNotSelected()
        composeRule.onNodeWithText(string(R.string.app_icon_applies_in_background)).assertExists()
    }

    @Test
    @Config(qualifiers = "h2400dp")
    fun `the pill switches the app icon between light and dark`() {
        val actions = mutableListOf<AppearanceAction>()
        show(SettingsUiState(appIcon = AppIcon.FOREST_LIGHT), onAction = { actions += it })
        variant(R.string.app_icon_dark).performClick()
        assertEquals(listOf(AppearanceAction.AppIconVariantChange(AppIconVariant.DARK)), actions)
    }

    @Test
    @Config(qualifiers = "h2400dp")
    fun `tapping a preview picks its palette`() {
        val actions = mutableListOf<AppearanceAction>()
        show(SettingsUiState(appIcon = AppIcon.ISLAND_DARK), onAction = { actions += it })
        variant(R.string.app_icon_dark).assertIsSelected()
        palette(R.string.app_icon_forest).performClick()
        assertEquals(listOf(AppearanceAction.AppIconPaletteChange(AppIconPalette.FOREST)), actions)
    }

    @Test
    @Config(qualifiers = "h2400dp")
    fun `the color group offers every palette with the stored one selected, and three contrast levels`() {
        show(SettingsUiState(colorPalette = ColorPalette.FERN, contrastLevel = ContrastLevel.MEDIUM))
        colorPalette(R.string.color_palette_fern).assertIsSelected().assertIsEnabled()
        listOf(
            R.string.color_palette_hydrangea,
            R.string.color_palette_orchid,
            R.string.color_palette_raspberry,
            R.string.color_palette_poppy,
            R.string.color_palette_jade,
            R.string.color_palette_spruce,
        ).forEach { colorPalette(it).assertIsNotSelected().assertIsEnabled() }
        assertTrue(topOf(R.string.color_palette_fern) > topOf(R.string.preferences_color))
        assertTrue(topOf(R.string.contrast_level) < topOf(R.string.use_dynamic_color))
        contrast(R.string.contrast_medium).assertIsOn()
        listOf(R.string.contrast_standard, R.string.contrast_high).forEach {
            contrast(it).assertIsOff().assertIsEnabled()
        }
    }

    @Test
    @Config(qualifiers = "h2400dp")
    fun `tapping a palette or a contrast level picks it`() {
        val actions = mutableListOf<AppearanceAction>()
        show(SettingsUiState(colorPalette = ColorPalette.FERN), onAction = { actions += it })
        colorPalette(R.string.color_palette_hydrangea).performClick()
        contrast(R.string.contrast_high).performClick()
        assertEquals(
            listOf(
                AppearanceAction.ColorPaletteChange(ColorPalette.HYDRANGEA),
                AppearanceAction.ContrastLevelChange(ContrastLevel.HIGH),
            ),
            actions,
        )
    }

    @Test
    @Config(qualifiers = "h2400dp")
    fun `while the colors come from the wallpaper, the palettes and contrast are off`() {
        show(SettingsUiState(useDynamicColor = true))
        colorPalette(R.string.color_palette_hydrangea).assertIsNotEnabled()
        colorPalette(R.string.color_palette_fern).assertIsNotEnabled()
        contrast(R.string.contrast_standard).assertIsNotEnabled()
    }

    @Test
    @Config(qualifiers = "h2800dp")
    fun `a now playing group follows the app icon, with the cover theme, book progress and wavy switches`() {
        show(SettingsUiState())
        val appIcon = topOf(R.string.preferences_app_icon)
        val nowPlaying = topOf(R.string.preferences_now_playing)
        val coverTheme = topOf(R.string.now_playing_cover_theme)
        val bookProgress = topOf(R.string.preferences_now_playing_book_progress)
        val wavy = topOf(R.string.preferences_now_playing_wavy_seek_bar)
        assertTrue(appIcon < nowPlaying)
        assertEquals(listOf(nowPlaying, coverTheme, bookProgress, wavy).sorted(), listOf(nowPlaying, coverTheme, bookProgress, wavy))
        assertTrue("the cover theme left the color group", coverTheme > appIcon)
    }

    @Test
    @Config(qualifiers = "h2800dp")
    fun `the now playing switches show the stored choices and flip them`() {
        val actions = mutableListOf<AppearanceAction>()
        show(
            SettingsUiState(useCoverTheme = true, showNowPlayingBookProgress = false, useWavySeekBar = true),
            onAction = { actions += it },
        )
        switch(R.string.now_playing_cover_theme).assertIsOn().performClick()
        switch(R.string.preferences_now_playing_book_progress).assertIsOff().performClick()
        switch(R.string.preferences_now_playing_wavy_seek_bar).assertIsOn().performClick()
        assertEquals(
            listOf(
                AppearanceAction.CoverThemeChange(false),
                AppearanceAction.NowPlayingBookProgressChange(true),
                AppearanceAction.WavySeekBarChange(false),
            ),
            actions,
        )
    }

    private fun switch(label: Int): SemanticsNodeInteraction = composeRule.onNode(hasText(string(label)) and isToggleable())

    private fun show(
        state: SettingsUiState,
        onAction: (AppearanceAction) -> Unit = {},
    ) {
        composeRule.setContent {
            AppearanceSettingsScreen(
                settingsState = state,
                onBackClick = {},
                onAction = onAction,
            )
        }
    }

    private fun moonlessNight(): SemanticsNodeInteraction =
        composeRule.onNode(hasText(string(R.string.theme_moonless_night)) and isToggleable())

    /** A segment of the app icon's Light/Dark pill: its label is its only text, unlike the theme options. */
    private fun variant(label: Int): SemanticsNodeInteraction = composeRule.onNode(hasOnlyText(string(label)) and isSelectable())

    private fun palette(label: Int): SemanticsNodeInteraction = composeRule.onNode(hasText(string(label)) and isSelectable())

    /** A color palette option, scrolled into view in the palette row first. */
    private fun colorPalette(label: Int): SemanticsNodeInteraction {
        composeRule
            .onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange))
            .performScrollToNode(hasText(string(label)))
        return palette(label)
    }

    private fun contrast(label: Int): SemanticsNodeInteraction = composeRule.onNode(hasText(string(label)) and isToggleable())

    private fun topOf(label: Int): Float =
        composeRule
            .onNodeWithText(string(label))
            .fetchSemanticsNode()
            .boundsInRoot.top

    private fun hasOnlyText(text: String) =
        SemanticsMatcher("has only the text '$text'") { node ->
            node.config.getOrNull(SemanticsProperties.Text)?.map { it.text } == listOf(text)
        }

    private fun string(id: Int): String = composeRule.activity.getString(id)
}
