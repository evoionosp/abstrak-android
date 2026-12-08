package org.evoionosp.abstrak.playback
import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SessionButtonsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun `by default skip back and forward take the places of previous and next, then comes add bookmark`() {
        val buttons = sessionButtons(context, SessionSkip())
        assertEquals(3, buttons.size)
        val (back, forward, bookmark) = buttons
        assertEquals(Player.COMMAND_SEEK_BACK, back.playerCommand)
        assertEquals(listOf(CommandButton.SLOT_BACK), back.slots.asList())
        assertEquals("Rewind 15 seconds", back.displayName.toString())
        assertEquals(Player.COMMAND_SEEK_FORWARD, forward.playerCommand)
        assertEquals(listOf(CommandButton.SLOT_FORWARD), forward.slots.asList())
        assertEquals("Forward 30 seconds", forward.displayName.toString())
        assertEquals(PlaybackCommands.ADD_BOOKMARK, bookmark.sessionCommand)
    }

    @Test
    fun `each skip button shows its length when Media3 has an icon for it, and the plain skip icon when not`() {
        val backIcons =
            mapOf(
                5 to CommandButton.ICON_SKIP_BACK_5,
                10 to CommandButton.ICON_SKIP_BACK_10,
                15 to CommandButton.ICON_SKIP_BACK_15,
                30 to CommandButton.ICON_SKIP_BACK_30,
                45 to CommandButton.ICON_SKIP_BACK,
            )
        val forwardIcons =
            mapOf(
                5 to CommandButton.ICON_SKIP_FORWARD_5,
                10 to CommandButton.ICON_SKIP_FORWARD_10,
                15 to CommandButton.ICON_SKIP_FORWARD_15,
                30 to CommandButton.ICON_SKIP_FORWARD_30,
                45 to CommandButton.ICON_SKIP_FORWARD,
            )
        backIcons.keys.forEach { seconds ->
            val (back, forward) = sessionButtons(context, SessionSkip(backwardSeconds = seconds, forwardSeconds = seconds))
            assertEquals(backIcons.getValue(seconds), back.icon)
            assertEquals(forwardIcons.getValue(seconds), forward.icon)
            assertEquals("Rewind $seconds seconds", back.displayName.toString())
            assertEquals("Forward $seconds seconds", forward.displayName.toString())
        }
    }

    @Test
    fun `going by chapters, previous and next chapter take those places, named for screen readers`() {
        val buttons = sessionButtons(context, SessionSkip(skipsChapters = true))
        assertEquals(3, buttons.size)
        val (previous, next, bookmark) = buttons
        assertEquals(Player.COMMAND_SEEK_TO_PREVIOUS, previous.playerCommand)
        assertEquals(CommandButton.ICON_PREVIOUS, previous.icon)
        assertEquals(listOf(CommandButton.SLOT_BACK), previous.slots.asList())
        assertEquals("Previous chapter", previous.displayName.toString())
        assertEquals(Player.COMMAND_SEEK_TO_NEXT, next.playerCommand)
        assertEquals(CommandButton.ICON_NEXT, next.icon)
        assertEquals(listOf(CommandButton.SLOT_FORWARD), next.slots.asList())
        assertEquals("Next chapter", next.displayName.toString())
        assertEquals(PlaybackCommands.ADD_BOOKMARK, bookmark.sessionCommand)
    }
}
