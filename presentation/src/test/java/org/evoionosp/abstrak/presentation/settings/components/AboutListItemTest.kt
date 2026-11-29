package org.evoionosp.abstrak.presentation.settings.components

import android.content.ClipboardManager
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.snackbar.SnackbarType
import org.evoionosp.abstrak.presentation.ui.message.LocalSnackbarController
import org.evoionosp.abstrak.presentation.ui.message.SnackbarController
import org.evoionosp.abstrak.presentation.ui.message.SnackbarMessage
import org.evoionosp.abstrak.presentation.ui.message.UiText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** On Android 14, which confirms a copy itself; [AboutListItem]'s `confirmsCopy` stands in for an earlier one. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AboutListItemTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val snackbar = SnackbarController()
    private val haptics = mutableListOf<HapticFeedbackType>()

    private val versionLine get() = composeRule.activity.getString(R.string.preferences_about_version, VERSION_NAME)
    private val copyright get() = composeRule.activity.getString(R.string.preferences_about_copyright)

    @Before
    fun setPackageVersion() {
        val activity = composeRule.activity
        shadowOf(activity.packageManager).getInternalMutablePackageInfo(activity.packageName).versionName = VERSION_NAME
    }

    private fun show(confirmsCopy: Boolean? = null) {
        composeRule.setContent {
            CompositionLocalProvider(
                LocalSnackbarController provides snackbar,
                LocalHapticFeedback provides
                    object : HapticFeedback {
                        override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                            haptics += hapticFeedbackType
                        }
                    },
            ) {
                if (confirmsCopy == null) AboutListItem() else AboutListItem(confirmsCopy = confirmsCopy)
            }
        }
        composeRule.waitForIdle()
    }

    /** The row as TalkBack has it: one node, both lines merged into it. */
    private fun row(): SemanticsNodeInteraction = composeRule.onNodeWithText(versionLine)

    private fun copied(): String? =
        composeRule.activity
            .getSystemService(ClipboardManager::class.java)
            .primaryClip
            ?.getItemAt(0)
            ?.text
            ?.toString()

    private fun nextMessage(): SnackbarMessage? = runBlocking { withTimeoutOrNull(500) { snackbar.messages.first() } }

    @Test
    fun `the first line is the app's name and the package's full version, over the copyright`() {
        show()
        assertEquals("Abstrak 1.0.0-play-debug", versionLine)
        assertEquals("\u00A9 2026 Shubh Patel. MIT License", copyright)
        val lines = row().fetchSemanticsNode().config[SemanticsProperties.Text].map { it.text }
        assertEquals(listOf(versionLine, copyright), lines)
    }

    @Test
    fun `a tap does nothing, and the row has no click action`() {
        show()
        assertFalse(row().fetchSemanticsNode().config.contains(SemanticsActions.OnClick))
        row().performTouchInput { click() }
        composeRule.waitForIdle()
        assertNull(copied())
        assertEquals(emptyList<HapticFeedbackType>(), haptics)
        assertNull(nextMessage())
    }

    @Test
    fun `a long press copies exactly the first line, with haptic feedback`() {
        show()
        row().performTouchInput { longClick() }
        composeRule.waitForIdle()
        assertEquals("Abstrak 1.0.0-play-debug", copied())
        assertEquals(listOf(HapticFeedbackType.LongPress), haptics)
    }

    @Test
    fun `TalkBack offers copying the version as the row's long-press action, and no click`() {
        show()
        val config = row().fetchSemanticsNode().config
        assertEquals(composeRule.activity.getString(R.string.preferences_about_copy_version), config[SemanticsActions.OnLongClick].label)
        assertFalse(config.contains(SemanticsActions.OnClick))
        assertNull(config.getOrNull(SemanticsProperties.Role))
        row().performSemanticsAction(SemanticsActions.OnLongClick)
        composeRule.waitForIdle()
        assertEquals("Abstrak 1.0.0-play-debug", copied())
    }

    @Test
    fun `from Android 13 a copy shows no snackbar, as the system confirms it`() {
        show()
        row().performTouchInput { longClick() }
        composeRule.waitForIdle()
        assertEquals("Abstrak 1.0.0-play-debug", copied())
        assertNull(nextMessage())
    }

    @Test
    fun `below Android 13 a copy says so in a snackbar`() {
        show(confirmsCopy = true)
        row().performTouchInput { longClick() }
        composeRule.waitForIdle()
        assertEquals("Abstrak 1.0.0-play-debug", copied())
        assertEquals(SnackbarMessage(UiText.Resource(R.string.copied), SnackbarType.INFO), nextMessage())
    }

    private companion object {
        const val VERSION_NAME = "1.0.0-play-debug"
    }
}
