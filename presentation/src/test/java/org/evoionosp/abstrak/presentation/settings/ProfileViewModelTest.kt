package org.evoionosp.abstrak.presentation.settings
import android.util.Log
import androidx.lifecycle.viewModelScope
import app.cash.turbine.test
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.evoionosp.abstrak.domain.audiobook.model.LastBook
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.evoionosp.abstrak.domain.bookmark.sync.PendingBookmarksFlusher
import org.evoionosp.abstrak.domain.session.AccountDataLock
import org.evoionosp.abstrak.domain.session.CoverArtCache
import org.evoionosp.abstrak.domain.session.DownloadStore
import org.evoionosp.abstrak.domain.session.LocalCatalogCleaner
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.session.PlayerLogoutHandler
import org.evoionosp.abstrak.domain.session.SessionChangeLock
import org.evoionosp.abstrak.domain.session.SessionStore
import org.evoionosp.abstrak.domain.session.usecase.ClearAccountDataUseCase
import org.evoionosp.abstrak.domain.session.usecase.LogoutUserUseCase
import org.evoionosp.abstrak.domain.session.usecase.ObserveSessionUseCase
import org.evoionosp.abstrak.domain.stats.sync.PendingListeningFlusher
import org.evoionosp.abstrak.domain.testing.FakeLastBookStore
import org.evoionosp.abstrak.domain.testing.FakeSessionStore
import org.evoionosp.abstrak.presentation.testing.CapturingTree
import org.evoionosp.abstrak.presentation.ui.message.SnackbarAction
import org.evoionosp.abstrak.presentation.ui.message.SnackbarController
import org.evoionosp.abstrak.presentation.ui.message.SnackbarMessage
import org.evoionosp.abstrak.presentation.ui.message.UiText
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test
import timber.log.Timber

@OptIn(ExperimentalCoroutinesApi::class)
class ProfileViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val applicationScope = CoroutineScope(dispatcher)

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        applicationScope.cancel()
        Dispatchers.resetMain()
    }

    @Test
    fun `the profile shows the signed-in username and server address`() =
        runTest {
            val viewModel = viewModel(FakeSessionStore(signedInSession()))
            viewModel.uiState.test {
                assertNull(awaitItem())
                assertEquals(ProfileUiState(username = "abstrak", serverUrl = "https://example.com"), awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `the profile is read as the page opens, so its first frame has it`() =
        runTest {
            // the main thread's immediate dispatch, as a page opens on it
            Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
            val viewModel = viewModel(FakeSessionStore(signedInSession()))
            assertEquals(ProfileUiState(username = "abstrak", serverUrl = "https://example.com"), viewModel.uiState.value)
        }

    @Test
    fun `logging out clears the snackbars shown for the account that left`() =
        runTest {
            val snackbar = SnackbarController()
            val viewModel = viewModel(FakeSessionStore(signedInSession()), snackbar = snackbar)
            snackbar.show(SnackbarMessage(UiText.Plain("Marked finished"), action = SnackbarAction(UiText.Plain("Undo")) { }))
            viewModel.logout()
            advanceUntilIdle()
            assertEquals(1, snackbar.clears.value)
            snackbar.info(UiText.Plain("next"))
            assertEquals(UiText.Plain("next"), snackbar.messages.first().text)
        }

    @Test
    fun `logging out empties the profile`() =
        runTest {
            val sessionStore = FakeSessionStore(signedInSession())
            val viewModel = viewModel(sessionStore)
            viewModel.uiState.test {
                skipItems(1)
                assertEquals("abstrak", awaitItem()?.username)
                viewModel.logout()
                advanceUntilIdle()
                assertNull(awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `logout runs the flow exposes progress and completes`() =
        runTest {
            val sessionStore = FakeSessionStore(signedInSession())
            val viewModel = viewModel(sessionStore)
            viewModel.isLoggingOut.test {
                assertEquals(false, awaitItem())
                viewModel.logout()
                runCurrent()
                assertEquals(true, awaitItem())
                advanceUntilIdle()
                assertEquals(false, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
            // whichever screen shows the profile then hears it's done
            viewModel.loggedOut.test { awaitItem() }
            assertNull(sessionStore.session.first())
        }

    @Test
    fun `a logout step that fails is logged as a warning with its cause`() =
        runTest {
            val playerGone = IllegalStateException("player gone")
            val sessionStore = FakeSessionStore(signedInSession())
            val viewModel = viewModel(sessionStore, playerLogoutHandler = PlayerLogoutHandler { throw playerGone })
            val logged = CapturingTree().also(Timber::plant)
            try {
                viewModel.logout()
                advanceUntilIdle()
                val entry = logged.entries.single()
                assertEquals(Log.WARN, entry.priority)
                assertEquals("Logging out: STOP_PLAYBACK failed", entry.message.lines().first())
                assertSame(playerGone, entry.throwable)
            } finally {
                Timber.uproot(logged)
            }
            // the rest of the logout still ran
            assertNull(sessionStore.session.first())
        }

    @Test
    fun `second logout while running is ignored`() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            var invocations = 0
            val sessionStore = FakeSessionStore(signedInSession())
            val viewModel =
                viewModel(
                    sessionStore,
                    playerLogoutHandler =
                        PlayerLogoutHandler {
                            invocations++
                            gate.await()
                        },
                )
            viewModel.logout()
            runCurrent()
            viewModel.logout()
            runCurrent()
            gate.complete(Unit)
            advanceUntilIdle()
            assertEquals(1, invocations)
        }

    @Test
    fun `logout finishes cleanup and delivers completion after the profile is destroyed`() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            val cleaning = CompletableDeferred<Unit>()
            val store = FakeSessionStore(signedInSession())
            val lastBook =
                FakeLastBookStore(
                    LastBook(
                        signedInSession().accountKey,
                        "library",
                        "book",
                        PlaybackProgress(10.0, 100.0, false, 1L),
                    ),
                )
            val snackbar = SnackbarController()
            val viewModel =
                viewModel(
                    store,
                    snackbar = snackbar,
                    downloadStore =
                        DownloadStore {
                            cleaning.complete(Unit)
                            gate.await()
                        },
                    lastBookStore = lastBook,
                )
            viewModel.logout()
            cleaning.await()
            assertNull(store.session.first())
            viewModel.viewModelScope.cancel()
            gate.complete(Unit)
            advanceUntilIdle()
            assertNull(store.dataOwner())
            assertNull(lastBook.lastBook)
            assertEquals(1, snackbar.clears.value)
            viewModel.loggedOut.test { awaitItem() }
        }

    private fun viewModel(
        sessionStore: SessionStore,
        playerLogoutHandler: PlayerLogoutHandler = PlayerLogoutHandler { },
        snackbar: SnackbarController = SnackbarController(),
        downloadStore: DownloadStore = DownloadStore { },
        lastBookStore: FakeLastBookStore = FakeLastBookStore(),
    ) = ProfileViewModel(
        observeSessionUseCase = ObserveSessionUseCase(sessionStore),
        logoutUserUseCase =
            LogoutUserUseCase(
                playerLogoutHandler = playerLogoutHandler,
                sessionStore = sessionStore,
                pendingBookmarksFlusher = PendingBookmarksFlusher { },
                pendingListeningFlusher = PendingListeningFlusher { },
                sessionChangeLock = SessionChangeLock(),
                clearAccountData =
                    ClearAccountDataUseCase(
                        downloadStore,
                        CoverArtCache { },
                        LocalCatalogCleaner { },
                        AccountDataLock(),
                        lastBookStore,
                    ),
            ),
        snackbar = snackbar,
        applicationScope = applicationScope,
        mainDispatcher = dispatcher,
    )

    private fun signedInSession() =
        LoginSession(
            accessToken = "access",
            refreshToken = "refresh",
            userId = "user-1",
            username = "abstrak",
            baseUrl = "https://example.com",
            accessTokenExpiresAtEpochSeconds = null,
        )
}
