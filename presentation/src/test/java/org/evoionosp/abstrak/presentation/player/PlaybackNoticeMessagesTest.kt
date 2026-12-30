package org.evoionosp.abstrak.presentation.player
import androidx.compose.material3.SnackbarDuration
import org.evoionosp.abstrak.playback.PlaybackFailure
import org.evoionosp.abstrak.playback.PlaybackNotice
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.snackbar.SnackbarType
import org.evoionosp.abstrak.presentation.ui.message.SnackbarMessage
import org.evoionosp.abstrak.presentation.ui.message.UiText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackNoticeMessagesTest {
    @Test
    fun `a book that couldn't play is an error saying why`() {
        val expected =
            mapOf(
                PlaybackFailure.OFFLINE to R.string.player_error_offline,
                PlaybackFailure.SERVER to R.string.player_error_server,
                PlaybackFailure.NO_AUDIO to R.string.player_error_no_audio,
                PlaybackFailure.NOT_FOUND to R.string.player_error_not_found,
                PlaybackFailure.UNKNOWN to R.string.player_error_unknown,
            )
        for ((failure, text) in expected) {
            assertEquals(error(text), PlaybackNotice.CouldNotPlay(failure).toSnackbarMessage(noGoTo))
        }
    }

    @Test
    fun `playback that stopped is an error saying why`() {
        val expected =
            mapOf(
                PlaybackFailure.OFFLINE to R.string.player_error_offline,
                PlaybackFailure.SERVER to R.string.player_stopped_server,
                PlaybackFailure.UNKNOWN to R.string.player_stopped_unknown,
            )
        for ((failure, text) in expected) {
            assertEquals(error(text), PlaybackNotice.Stopped(failure).toSnackbarMessage(noGoTo))
        }
    }

    @Test
    fun `a move to where another device got to is news with the position`() {
        assertEquals(
            SnackbarMessage(UiText.Resource(R.string.player_moved_to_server_progress, listOf("1:30:05")), SnackbarType.INFO),
            PlaybackNotice.MovedToServerProgress(5_405.6).toSnackbarMessage(noGoTo),
        )
    }

    @Test
    fun `a jump ahead to where another device got to is news with the position`() {
        assertEquals(
            SnackbarMessage(UiText.Resource(R.string.player_jumped_to_server_place, listOf("3:12:05")), SnackbarType.INFO),
            PlaybackNotice.JumpedAheadToServerPlace(11_525.0).toSnackbarMessage(noGoTo),
        )
    }

    @Test
    fun `a place behind, from another device, is offered with Go there, which takes that book there`() {
        val wentTo = mutableListOf<Pair<String, Double>>()
        val message = PlaybackNotice.ServerPlaceBehind("book-1", 9_910.0).toSnackbarMessage { id, seconds -> wentTo += id to seconds }
        assertEquals(UiText.Resource(R.string.player_server_place_behind, listOf("2:45:10")), message.text)
        assertEquals(SnackbarType.INFO, message.type)
        assertEquals(SnackbarDuration.Long, message.duration)
        assertEquals(UiText.Resource(R.string.player_go_to_server_place), message.action?.label)
        message.action!!.onAction()
        assertEquals(listOf("book-1" to 9_910.0), wentTo)
    }

    @Test
    fun `loads failing while the book plays on is a warning that more of it can't come`() {
        assertEquals(
            SnackbarMessage(UiText.Resource(R.string.player_stream_trouble), SnackbarType.WARNING),
            PlaybackNotice.StreamTrouble.toSnackbarMessage(noGoTo),
        )
    }

    @Test
    fun `only places from other devices, and loads failing while the book plays on, are news of the moment`() {
        assertTrue(PlaybackNotice.MovedToServerProgress(1.0).isNewsOfTheMoment)
        assertTrue(PlaybackNotice.JumpedAheadToServerPlace(1.0).isNewsOfTheMoment)
        assertTrue(PlaybackNotice.ServerPlaceBehind("book-1", 1.0).isNewsOfTheMoment)
        assertTrue(PlaybackNotice.StreamTrouble.isNewsOfTheMoment)
        assertFalse(PlaybackNotice.CouldNotPlay(PlaybackFailure.OFFLINE).isNewsOfTheMoment)
        assertFalse(PlaybackNotice.Stopped(PlaybackFailure.SERVER).isNewsOfTheMoment)
    }

    private val noGoTo: (String, Double) -> Unit = { _, _ -> }

    private fun error(text: Int) = SnackbarMessage(UiText.Resource(text), SnackbarType.ERROR)
}
