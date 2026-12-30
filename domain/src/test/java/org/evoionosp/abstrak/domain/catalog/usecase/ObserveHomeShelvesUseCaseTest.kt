package org.evoionosp.abstrak.domain.catalog.usecase
import app.cash.turbine.test
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.evoionosp.abstrak.domain.catalog.CatalogRefreshTracker
import org.evoionosp.abstrak.domain.catalog.CatalogRefreshes
import org.evoionosp.abstrak.domain.catalog.FinishedRefresh
import org.evoionosp.abstrak.domain.catalog.ShelfPicks
import org.evoionosp.abstrak.domain.catalog.model.HomeShelves
import org.evoionosp.abstrak.domain.catalog.model.ShelvesContent
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.SyncStatus
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.testing.FakeAudiobookRepository
import org.evoionosp.abstrak.domain.testing.FakeConnectivityObserver
import org.evoionosp.abstrak.domain.testing.FakeLibraryRepository
import org.evoionosp.abstrak.domain.testing.FakeSessionStore
import org.evoionosp.abstrak.domain.testing.testAudiobook
import org.evoionosp.abstrak.domain.testing.testLibrary
import org.evoionosp.abstrak.domain.time.WallClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ObserveHomeShelvesUseCaseTest {
    private val session =
        LoginSession(
            accessToken = "access-1",
            refreshToken = "refresh-1",
            userId = "user-1",
            username = "demo",
            baseUrl = "https://example.com",
            signInId = "sign-in-1",
        )
    private val synced = SyncStatus.Success(lastSyncedAtMillis = 1_000L)
    private val books = listOf(testAudiobook("dune"), testAudiobook("emma"))
    private val shelf = listOf(testAudiobook("emma"))
    private val picks = ShelfPicks("lib-1", DAY, started = emptySet())

    @Test
    fun `a synced library shows its books and shelf, from the device`() =
        runTest {
            val graph = graph(libraries = listOf(testLibrary(isSelected = true)))
            graph.audiobooks.setAudiobooks("lib-1", books)
            graph.audiobooks.continueListening = shelf
            graph.audiobooks.setSyncStatus("lib-1", synced)
            graph.useCase().test {
                assertEquals(
                    HomeShelves(
                        signInKey = "sign-in-1",
                        libraries = listOf(testLibrary(isSelected = true)),
                        library = testLibrary(isSelected = true),
                        syncStatus = synced,
                        content = content(books, shelf),
                    ),
                    awaitItem(),
                )
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `a sync that runs or fails keeps the books`() =
        runTest {
            val graph = graph(libraries = listOf(testLibrary(isSelected = true)))
            graph.audiobooks.setAudiobooks("lib-1", books)
            graph.audiobooks.setSyncStatus("lib-1", synced)
            graph.useCase().test {
                assertEquals(content(books, emptyList()), awaitItem()?.content)
                graph.audiobooks.setSyncStatus("lib-1", SyncStatus.Syncing(lastSyncedAtMillis = 1_000L))
                assertEquals(content(books, emptyList()), awaitItem()?.content)
                graph.audiobooks.setSyncStatus("lib-1", SyncStatus.Stale(1_000L, CatalogError.NETWORK))
                assertEquals(content(books, emptyList()), awaitItem()?.content)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `a library that never synced loads while its first sync runs, then shows what it brought`() =
        runTest {
            val graph = graph(libraries = listOf(testLibrary(isSelected = true)))
            graph.useCase().test {
                assertEquals(ShelvesContent.Loading, awaitItem()?.content)
                graph.audiobooks.setSyncStatus("lib-1", SyncStatus.Syncing())
                val syncing = awaitItem()
                assertEquals(ShelvesContent.Loading, syncing?.content)
                assertEquals(SyncStatus.Syncing(), syncing?.syncStatus)
                graph.audiobooks.setAudiobooks("lib-1", books)
                assertEquals(ShelvesContent.Loading, awaitItem()?.content)
                graph.audiobooks.setSyncStatus("lib-1", synced)
                assertEquals(content(books, emptyList()), awaitItem()?.content)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `offline, a library that never synced is unavailable rather than loading forever`() =
        runTest {
            val graph = graph(libraries = listOf(testLibrary(isSelected = true)), online = false)
            graph.useCase().test {
                assertEquals(ShelvesContent.Unavailable(CatalogError.CONNECTIVITY_UNAVAILABLE), awaitItem()?.content)
                graph.connectivity.setConnected(true)
                assertEquals(ShelvesContent.Loading, awaitItem()?.content)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `the selected library is the one shown, else the first`() =
        runTest {
            val graph = graph(libraries = listOf(testLibrary(), testLibrary(id = "lib-2", isSelected = true)))
            graph.useCase().test {
                assertEquals("lib-2", awaitItem()?.library?.id)
                cancelAndIgnoreRemainingEvents()
            }
            val unselected = graph(libraries = listOf(testLibrary(), testLibrary(id = "lib-2")))
            unselected.useCase().test {
                assertEquals("lib-1", awaitItem()?.library?.id)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `switching library shows the new library's own state`() =
        runTest {
            val graph = graph(libraries = listOf(testLibrary(isSelected = true), testLibrary(id = "lib-2")))
            graph.audiobooks.setAudiobooks("lib-1", books)
            graph.audiobooks.setSyncStatus("lib-1", synced)
            graph.useCase().test {
                assertEquals(content(books, emptyList()), awaitItem()?.content)
                graph.libraries.selectLibrary("lib-2")
                val switched = awaitItem()
                assertEquals("lib-2", switched?.library?.id)
                assertEquals(ShelvesContent.Loading, switched?.content)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `no one signed in has no shelves, and each sign-in reads its own`() =
        runTest {
            val graph = graph(libraries = listOf(testLibrary(isSelected = true)), signedIn = null)
            graph.useCase().test {
                assertNull(awaitItem())
                graph.sessions.saveSession(session)
                assertEquals("sign-in-1", awaitItem()?.signInKey)
                graph.sessions.saveSession(session.copy(signInId = "sign-in-2"))
                assertEquals("sign-in-2", awaitItem()?.signInKey)
                graph.sessions.clearSession()
                assertNull(awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `with no library on the device, the library list loads, or says the server has none`() =
        runTest {
            val graph = graph(libraries = emptyList())
            graph.useCase().test {
                val first = awaitItem()
                assertEquals(ShelvesContent.Loading, first?.content)
                assertEquals(SyncStatus.Idle, first?.syncStatus)
                graph.tracker.track("sign-in-1") {
                    val running = awaitItem()
                    assertEquals(ShelvesContent.Loading, running?.content)
                    assertEquals(SyncStatus.Syncing(), running?.syncStatus)
                    RefreshHomeCatalogResult.Failure(CatalogError.NO_AUDIOBOOK_LIBRARIES)
                }
                assertEquals(ShelvesContent.Empty, awaitItem()?.content)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `the shelves are picked for the day from the books and their records on the device`() =
        runTest {
            val graph = graph(libraries = listOf(testLibrary(isSelected = true)))
            val library = (1..20).map { testAudiobook("book-$it").copy(addedAtMillis = it * 1_000L) }
            graph.audiobooks.setAudiobooks("lib-1", library)
            graph.audiobooks.setSyncStatus("lib-1", synced)
            graph.useCase().test {
                val first = awaitItem()?.content as ShelvesContent.Books
                assertEquals((20 downTo 9).map { "book-$it" }, first.recentlyAdded.map { it.id })
                assertEquals(ShelfPicks("lib-1", DAY, emptySet()).discover(library), first.discover)
                graph.audiobooks.deviceProgress.value =
                    mapOf(first.discover.first().id to PlaybackProgress(1.0, 300.0, isFinished = false, lastUpdateMillis = 1L))
                val started = awaitItem()?.content as ShelvesContent.Books
                assertEquals(ShelfPicks("lib-1", DAY, setOf(first.discover.first().id)).discover(library), started.discover)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `a library that never synced loads, offline is unavailable, and a failed first sync says why`() {
        assertEquals(ShelvesContent.Loading, libraryContent(emptyList(), emptyList(), SyncStatus.Idle, canSync = true, picks))
        assertEquals(ShelvesContent.Loading, libraryContent(emptyList(), emptyList(), SyncStatus.Syncing(), canSync = false, picks))
        assertEquals(
            ShelvesContent.Unavailable(CatalogError.CONNECTIVITY_UNAVAILABLE),
            libraryContent(emptyList(), emptyList(), SyncStatus.Idle, canSync = false, picks),
        )
        assertEquals(
            ShelvesContent.Unavailable(CatalogError.NETWORK),
            libraryContent(emptyList(), emptyList(), SyncStatus.Failed(CatalogError.NETWORK), canSync = true, picks),
        )
        // a few books came with Continue Listening: still not a library that synced
        assertEquals(
            ShelvesContent.Unavailable(CatalogError.AUTH),
            libraryContent(shelf, shelf, SyncStatus.Stale(null, CatalogError.AUTH), canSync = true, picks),
        )
        // it failed for being offline, and the device is back online: a sync runs now
        assertEquals(
            ShelvesContent.Loading,
            libraryContent(emptyList(), emptyList(), SyncStatus.Failed(CatalogError.CONNECTIVITY_UNAVAILABLE), canSync = true, picks),
        )
    }

    @Test
    fun `only a library that synced can be empty, offline too`() {
        assertEquals(ShelvesContent.Empty, libraryContent(emptyList(), emptyList(), synced, canSync = true, picks))
        assertEquals(ShelvesContent.Empty, libraryContent(emptyList(), emptyList(), synced, canSync = false, picks))
        assertEquals(content(books, shelf), libraryContent(books, shelf, synced, canSync = false, picks))
    }

    @Test
    fun `with no library on the device, offline or a failed refresh is unavailable, another sign-in's says nothing`() {
        val idle = CatalogRefreshes()
        assertEquals(
            ShelvesContent.Unavailable(CatalogError.CONNECTIVITY_UNAVAILABLE),
            libraryListContent(idle, last = null, canSync = false),
        )
        assertEquals(
            ShelvesContent.Unavailable(CatalogError.NETWORK),
            libraryListContent(idle, RefreshHomeCatalogResult.Failure(CatalogError.NETWORK), canSync = true),
        )
        assertEquals(
            ShelvesContent.Loading,
            libraryListContent(idle, RefreshHomeCatalogResult.Failure(CatalogError.CONNECTIVITY_UNAVAILABLE), canSync = true),
        )
        assertEquals(ShelvesContent.Loading, libraryListContent(idle, last = null, canSync = true))
        assertEquals(
            ShelvesContent.Loading,
            libraryListContent(CatalogRefreshes(running = 1), RefreshHomeCatalogResult.Failure(CatalogError.NETWORK), canSync = false),
        )
        val otherSignIn =
            CatalogRefreshes(last = FinishedRefresh("sign-in-0", RefreshHomeCatalogResult.Failure(CatalogError.NO_AUDIOBOOK_LIBRARIES)))
        assertEquals(ShelvesContent.Loading, libraryListContent(otherSignIn, otherSignIn.lastFor("sign-in-1"), canSync = true))
    }

    @Test
    fun `Discover changes at local midnight with no change to the catalog`() =
        runTest {
            val zone = ZoneId.of("Pacific/Auckland")
            val midnight =
                DAY
                    .plusDays(1)
                    .atStartOfDay(zone)
                    .toInstant()
                    .toEpochMilli()
            val graph =
                graph(
                    libraries = listOf(testLibrary(isSelected = true)),
                    clock = WallClock { midnight - 1_000 + testScheduler.currentTime },
                    zone = { zone },
                )
            val candidates = (1..20).map { testAudiobook("book-$it") }
            graph.audiobooks.setAudiobooks("lib-1", candidates)
            graph.audiobooks.setSyncStatus("lib-1", synced)
            graph.useCase().test {
                assertEquals(picks.discover(candidates), (awaitItem()?.content as ShelvesContent.Books).discover)
                advanceTimeBy(999)
                expectNoEvents()
                advanceTimeBy(1)
                runCurrent()
                val tomorrow = picks.copy(day = DAY.plusDays(1)).discover(candidates)
                assertEquals(tomorrow, (awaitItem()?.content as ShelvesContent.Books).discover)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `Discover uses the current zone on the next shelf update`() =
        runTest {
            var zone = ZoneId.of("UTC")
            val beforeMidnight =
                DAY
                    .atTime(23, 0)
                    .atZone(zone)
                    .toInstant()
                    .toEpochMilli()
            val graph =
                graph(
                    libraries = listOf(testLibrary(isSelected = true)),
                    clock = WallClock { beforeMidnight + testScheduler.currentTime },
                    zone = { zone },
                )
            val candidates = (1..20).map { testAudiobook("book-$it") }
            graph.audiobooks.setAudiobooks("lib-1", candidates)
            graph.audiobooks.setSyncStatus("lib-1", synced)
            graph.useCase().test {
                assertEquals(picks.discover(candidates), (awaitItem()?.content as ShelvesContent.Books).discover)
                zone = ZoneId.of("Europe/Paris")
                graph.connectivity.setConnected(false)
                val tomorrow = picks.copy(day = DAY.plusDays(1)).discover(candidates)
                assertEquals(tomorrow, (awaitItem()?.content as ShelvesContent.Books).discover)
                cancelAndIgnoreRemainingEvents()
            }
        }

    private fun graph(
        libraries: List<org.evoionosp.abstrak.domain.library.model.AudiobookLibrary>,
        online: Boolean = true,
        signedIn: LoginSession? = session,
        clock: WallClock = WallClock { NOON },
        zone: () -> ZoneId = ZoneId::systemDefault,
    ): Graph {
        val sessions = FakeSessionStore(signedIn)
        val libraryRepository =
            FakeLibraryRepository(libraries = libraries, selectedLibrary = libraries.firstOrNull { it.isSelected })
        val audiobooks = FakeAudiobookRepository()
        val connectivity = FakeConnectivityObserver(initiallyConnected = online)
        val tracker = CatalogRefreshTracker()
        return Graph(
            useCase = ObserveHomeShelvesUseCase(sessions, libraryRepository, audiobooks, connectivity, tracker, clock, zone),
            sessions = sessions,
            libraries = libraryRepository,
            audiobooks = audiobooks,
            connectivity = connectivity,
            tracker = tracker,
        )
    }

    /** A library's content, its shelves picked as [picks] does. */
    private fun content(
        books: List<Audiobook>,
        shelf: List<Audiobook>,
    ) = ShelvesContent.Books(books, shelf, picks.recentlyAdded(books), picks.discover(books))

    private class Graph(
        val useCase: ObserveHomeShelvesUseCase,
        val sessions: FakeSessionStore,
        val libraries: FakeLibraryRepository,
        val audiobooks: FakeAudiobookRepository,
        val connectivity: FakeConnectivityObserver,
        val tracker: CatalogRefreshTracker,
    )

    private companion object {
        val DAY: LocalDate = LocalDate.of(2026, 12, 1)

        /** Noon on [DAY], where the device is. */
        val NOON =
            DAY
                .atTime(12, 0)
                .atZone(ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli()
    }
}
