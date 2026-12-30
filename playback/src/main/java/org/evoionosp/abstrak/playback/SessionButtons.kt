package org.evoionosp.abstrak.playback
import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton

/**
 * The buttons the notification, the lock screen and cars show around play and pause: skip back and forward in place of
 * previous and next, or previous and next chapter when [skip] goes by chapters, then Add bookmark.
 */
@OptIn(UnstableApi::class)
internal fun sessionButtons(
    context: Context,
    skip: SessionSkip,
): List<CommandButton> {
    val addBookmark =
        CommandButton
            .Builder(CommandButton.ICON_BOOKMARK_UNFILLED)
            .setDisplayName(context.getString(R.string.playback_add_bookmark))
            .setSessionCommand(PlaybackCommands.ADD_BOOKMARK)
            .build()
    if (skip.skipsChapters) {
        return listOf(
            CommandButton
                .Builder(CommandButton.ICON_PREVIOUS)
                .setDisplayName(context.getString(R.string.playback_previous_chapter))
                .setPlayerCommand(Player.COMMAND_SEEK_TO_PREVIOUS)
                .setSlots(CommandButton.SLOT_BACK)
                .build(),
            CommandButton
                .Builder(CommandButton.ICON_NEXT)
                .setDisplayName(context.getString(R.string.playback_next_chapter))
                .setPlayerCommand(Player.COMMAND_SEEK_TO_NEXT)
                .setSlots(CommandButton.SLOT_FORWARD)
                .build(),
            addBookmark,
        )
    }
    val back = skip.backwardSeconds
    val forward = skip.forwardSeconds
    val resources = context.resources
    return listOf(
        CommandButton
            .Builder(skipBackIcon(back))
            .setDisplayName(resources.getQuantityString(R.plurals.playback_skip_backward, back, back))
            .setPlayerCommand(Player.COMMAND_SEEK_BACK)
            .setSlots(CommandButton.SLOT_BACK)
            .build(),
        CommandButton
            .Builder(skipForwardIcon(forward))
            .setDisplayName(resources.getQuantityString(R.plurals.playback_skip_forward, forward, forward))
            .setPlayerCommand(Player.COMMAND_SEEK_FORWARD)
            .setSlots(CommandButton.SLOT_FORWARD)
            .build(),
        addBookmark,
    )
}

/** Media3 has numbered icons for some lengths; the others get the plain one. */
@OptIn(UnstableApi::class)
private fun skipBackIcon(seconds: Int): Int =
    when (seconds) {
        5 -> CommandButton.ICON_SKIP_BACK_5
        10 -> CommandButton.ICON_SKIP_BACK_10
        15 -> CommandButton.ICON_SKIP_BACK_15
        30 -> CommandButton.ICON_SKIP_BACK_30
        else -> CommandButton.ICON_SKIP_BACK
    }

@OptIn(UnstableApi::class)
private fun skipForwardIcon(seconds: Int): Int =
    when (seconds) {
        5 -> CommandButton.ICON_SKIP_FORWARD_5
        10 -> CommandButton.ICON_SKIP_FORWARD_10
        15 -> CommandButton.ICON_SKIP_FORWARD_15
        30 -> CommandButton.ICON_SKIP_FORWARD_30
        else -> CommandButton.ICON_SKIP_FORWARD
    }
