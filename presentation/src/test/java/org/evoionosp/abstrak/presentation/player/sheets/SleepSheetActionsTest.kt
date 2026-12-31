package org.evoionosp.abstrak.presentation.player.sheets

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.evoionosp.abstrak.playback.SleepTimerState
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.theme.AbstrakTheme
import org.evoionosp.abstrak.presentation.designsystem.theme.ThemePreference
import org.evoionosp.abstrak.presentation.player.PlayerAction
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class SleepSheetActionsTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()
    private val actions = mutableListOf<PlayerAction>()

    @Test
    fun `a preset is kept for next time, and starts the timer`() {
        show(SleepTimerState.Off, persistedMinutes = 30)
        composeRule.onNodeWithText("30:00").assertExists()
        listOf("15m", "30m", "45m", "60m", "90m").forEach { preset(it).assertIsEnabled() }
        preset("45m").performClick()
        composeRule.onNodeWithText("45:00").assertExists()
        button(R.string.now_playing_sleep_start_timer).performClick()
        assertEquals(listOf(PlayerAction.SaveSleepTimerMinutes(45), PlayerAction.ArmSleepTimer(45)), actions)
    }

    @Test
    fun `a timer that runs shows what's left, and can only be stopped`() {
        show(SleepTimerState.Timer(endsAtMs = 90_000L), remainingMs = 90_000L)
        composeRule.onNodeWithText("1:30").assertExists()
        preset("45m").assertIsNotEnabled()
        chapterSwitch().assertIsNotEnabled()
        button(R.string.now_playing_sleep_stop_timer).performClick()
        assertEquals(listOf<PlayerAction>(PlayerAction.CancelSleepTimer), actions)
    }

    @Test
    fun `the end of the chapter is switched on`() {
        show(SleepTimerState.Off)
        chapterSwitch().assertIsOff().performClick()
        assertEquals(listOf<PlayerAction>(PlayerAction.ArmSleepEndOfChapter), actions)
    }

    @Test
    fun `waiting for the end of the chapter, only its switch works`() {
        show(SleepTimerState.EndOfChapter(targetBookSeconds = 100.0))
        composeRule.onNodeWithText(string(R.string.now_playing_sleep_end_of_chapter)).assertExists()
        button(R.string.now_playing_sleep_start_timer).assertIsNotEnabled()
        preset("45m").assertIsNotEnabled()
        chapterSwitch().assertIsOn().performClick()
        assertEquals(listOf<PlayerAction>(PlayerAction.CancelSleepTimer), actions)
    }

    @Test
    fun `without a chapter to end, its switch is off`() {
        show(SleepTimerState.Off, endOfChapterAvailable = false)
        chapterSwitch().assertIsNotEnabled()
        button(R.string.now_playing_sleep_start_timer).assertIsEnabled()
    }

    private fun show(
        sleepTimer: SleepTimerState,
        remainingMs: Long? = null,
        endOfChapterAvailable: Boolean = true,
        persistedMinutes: Int = 30,
    ) {
        composeRule.setContent {
            AbstrakTheme(themePreference = ThemePreference.LIGHT, animateColors = false) {
                SleepSheet(
                    sleepTimer = sleepTimer,
                    sleepRemainingMs = remainingMs,
                    currentChapterTitle = "Chapter 1",
                    endOfChapterAvailable = endOfChapterAvailable,
                    persistedMinutes = persistedMinutes,
                    onAction = { actions += it },
                    onDismiss = {},
                )
            }
        }
        composeRule.waitForIdle()
    }

    private fun string(id: Int) = composeRule.activity.getString(id)

    private fun preset(label: String) = composeRule.onNode(hasText(label) and hasClickAction())

    private fun button(id: Int) = composeRule.onNode(hasText(string(id)) and hasClickAction())

    private fun chapterSwitch() = composeRule.onNode(hasText(string(R.string.now_playing_sleep_stop_at_end_of_chapter)) and isToggleable())
}
