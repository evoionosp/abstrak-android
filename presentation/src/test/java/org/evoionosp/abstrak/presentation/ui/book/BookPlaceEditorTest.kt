package org.evoionosp.abstrak.presentation.ui.book

import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.evoionosp.abstrak.domain.audiobook.usecase.ProgressSaveResult
import org.evoionosp.abstrak.domain.audiobook.usecase.SetBookPositionUseCase
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.session.usecase.GetCurrentSessionUseCase
import org.evoionosp.abstrak.playback.PlaybackConnection
import org.evoionosp.abstrak.playback.PlaybackState
import org.junit.Assert.assertEquals
import org.junit.Test

class BookPlaceEditorTest {
    /** Runs its coroutines through [delegate], and says whether one of them is running right now. */
    private class TrackingDispatcher(
        private val delegate: CoroutineDispatcher,
    ) : CoroutineDispatcher() {
        var running = false
            private set

        override fun dispatch(
            context: CoroutineContext,
            block: Runnable,
        ) {
            delegate.dispatch(
                context,
                Runnable {
                    running = true
                    try {
                        block.run()
                    } finally {
                        running = false
                    }
                },
            )
        }
    }

    @Test
    fun `the screen hears what became of a move on the main thread, not on the app scope's`() =
        runTest {
            val background = StandardTestDispatcher(testScheduler, name = "background")
            val main = TrackingDispatcher(StandardTestDispatcher(testScheduler, name = "main"))
            val playback = mockk<PlaybackConnection>(relaxUnitFun = true)
            every { playback.playbackState } returns MutableStateFlow(PlaybackState())
            val setBookPosition = mockk<SetBookPositionUseCase>()
            coEvery { setBookPosition(any(), any(), any(), any(), any(), any(), any()) } coAnswers {
                yield() // the save goes out and comes back
                ProgressSaveResult.SAVED
            }
            val signedIn = mockk<GetCurrentSessionUseCase>()
            coEvery { signedIn() } returns
                LoginSession("token", null, "user-1", "reader", "https://abs.example.com", signInId = "sign-in-1")
            val editor = BookPlaceEditor(playback, setBookPosition, signedIn, CoroutineScope(SupervisorJob() + background), main)
            var heard: Pair<BookPlaceMove, Boolean>? = null
            editor.move(
                libraryId = "lib-1",
                audiobookId = "book-1",
                from = BookPlace(120.0, isFinished = false),
                place = BookPlace(0.0, isFinished = false),
                totalSeconds = 300.0,
            ) { moved -> heard = moved to main.running }
            advanceUntilIdle()
            // the page's state is the main thread's, so that's where the answer arrives
            assertEquals(BookPlaceMove(ProgressSaveResult.SAVED, "sign-in-1") to true, heard)
        }
}
