package org.evoionosp.abstrak.presentation.ui.bookmark

import app.cash.turbine.test
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.domain.bookmark.model.Bookmark
import org.evoionosp.abstrak.domain.bookmark.usecase.AddBookmarkUseCase
import org.evoionosp.abstrak.domain.bookmark.usecase.DeleteBookmarkUseCase
import org.evoionosp.abstrak.domain.bookmark.usecase.ObserveBookmarksUseCase
import org.evoionosp.abstrak.domain.bookmark.usecase.RefreshBookmarksUseCase
import org.evoionosp.abstrak.domain.bookmark.usecase.RenameBookmarkUseCase
import org.evoionosp.abstrak.domain.bookmark.usecase.RestoreBookmarkUseCase
import org.evoionosp.abstrak.domain.bookmark.usecase.SchedulePendingBookmarkSyncUseCase
import org.evoionosp.abstrak.domain.bookmark.usecase.SyncBookmarksUseCase
import org.evoionosp.abstrak.domain.session.usecase.GetCurrentSessionUseCase
import org.evoionosp.abstrak.domain.session.usecase.GetValidSessionUseCase
import org.evoionosp.abstrak.domain.testing.EnglishNames
import org.evoionosp.abstrak.domain.testing.FakeBookmarkRepository
import org.evoionosp.abstrak.domain.testing.FakeBookmarkSyncScheduler
import org.evoionosp.abstrak.domain.testing.FakeSessionStore
import org.evoionosp.abstrak.domain.time.WallClock
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.ui.message.UiText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BookmarkListControllerTest {
    private val mark = Bookmark("book-1", 42.0, "Spice", 1L)
    private val repository = FakeBookmarkRepository(listOf(mark))
    private val scheduler = FakeBookmarkSyncScheduler()

    private fun interactions(): BookmarkInteractions {
        val getValidSession = io.mockk.mockk<GetValidSessionUseCase>()
        io.mockk.coEvery { getValidSession() } returns null
        return BookmarkInteractions(
            observe = ObserveBookmarksUseCase(repository),
            add = AddBookmarkUseCase(repository, scheduler, WallClock { 1L }, EnglishNames),
            rename = RenameBookmarkUseCase(repository, scheduler),
            delete = DeleteBookmarkUseCase(repository, scheduler),
            restore = RestoreBookmarkUseCase(repository, scheduler),
            refresh =
                RefreshBookmarksUseCase(
                    SyncBookmarksUseCase(repository, getValidSession),
                    SchedulePendingBookmarkSyncUseCase(repository, scheduler),
                    GetCurrentSessionUseCase(FakeSessionStore(null)),
                ),
        )
    }

    @Test
    fun `renaming opens the dialog, and saving closes it with the new title`() =
        runTest(UnconfinedTestDispatcher()) {
            val controller = BookmarkListController(interactions(), backgroundScope)
            controller.withRenaming(ObserveBookmarksUseCase(repository)("book-1")).test {
                assertNull(awaitItem().toRename)
                controller.requestRename(mark)
                assertEquals(mark, awaitItem().toRename)
                controller.rename(mark, "Melange")
                var state = awaitItem()
                while (state.bookmarks.single().title != "Melange" || state.toRename != null) state = awaitItem()
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `a bookmark deleted while its rename dialog is open has nothing left to rename`() =
        runTest(UnconfinedTestDispatcher()) {
            val controller = BookmarkListController(interactions(), backgroundScope)
            controller.withRenaming(ObserveBookmarksUseCase(repository)("book-1")).test {
                awaitItem()
                controller.requestRename(mark)
                assertEquals(mark, awaitItem().toRename)
                repository.deleteBookmark("book-1", 42.0)
                var state = awaitItem()
                while (state.bookmarks.isNotEmpty()) state = awaitItem()
                assertNull(state.toRename)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `deleting says so with Undo, which brings the bookmark back`() =
        runTest(UnconfinedTestDispatcher()) {
            val controller = BookmarkListController(interactions(), backgroundScope)
            controller.messages.test {
                controller.delete(mark)
                assertEquals(emptyList<Bookmark>(), repository.bookmarks.value)
                val message = awaitItem()
                assertEquals(UiText.Resource(R.string.bookmark_deleted), message.text)
                assertEquals(UiText.Resource(R.string.bookmark_undo), message.action?.label)
                message.action?.onAction?.invoke()
                assertEquals(listOf(mark), repository.bookmarks.value)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `a delete tapped twice deletes once and says so once`() =
        runTest {
            val screen = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
            val controller = BookmarkListController(interactions(), screen)
            controller.messages.test {
                controller.delete(mark)
                controller.delete(mark)
                advanceUntilIdle()
                assertEquals(UiText.Resource(R.string.bookmark_deleted), awaitItem().text)
                expectNoEvents()
            }
            assertEquals(1, scheduler.scheduled)
            screen.cancel()
        }

    @Test
    fun `a rename saved twice renames once`() =
        runTest {
            val screen = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
            val controller = BookmarkListController(interactions(), screen)
            controller.rename(mark, "Melange")
            controller.rename(mark, "Melange")
            advanceUntilIdle()
            assertEquals(
                "Melange",
                repository.bookmarks.value
                    .single()
                    .title,
            )
            assertEquals(1, scheduler.scheduled)
            screen.cancel()
        }

    @Test
    fun `an Undo tapped after the screen is gone still brings the bookmark back`() =
        runTest(UnconfinedTestDispatcher()) {
            val screen = CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher(testScheduler))
            val controller = BookmarkListController(interactions(), screen, undoScope = backgroundScope)
            controller.messages.test {
                controller.delete(mark)
                val undo = awaitItem().action!!
                screen.cancel()
                undo.onAction()
                assertEquals(listOf(mark), repository.bookmarks.value)
                cancelAndIgnoreRemainingEvents()
            }
        }
}
