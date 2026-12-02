package org.evoionosp.abstrak.data.library.repository
import io.mockk.every
import io.mockk.mockk
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import org.evoionosp.abstrak.data.audiobook.local.entity.AudiobookEntity
import org.evoionosp.abstrak.data.library.local.db.AbstrakDatabase
import org.evoionosp.abstrak.data.library.local.entity.LibraryEntity
import org.evoionosp.abstrak.data.library.local.entity.LibrarySyncStateEntity
import org.evoionosp.abstrak.data.library.remote.api.AudiobookshelfLibraryServiceFactory
import org.evoionosp.abstrak.data.test.DEAD_URL
import org.evoionosp.abstrak.data.test.FakeConnectivityObserver
import org.evoionosp.abstrak.data.test.MockWebServerRule
import org.evoionosp.abstrak.data.test.TestDatabase
import org.evoionosp.abstrak.data.test.testManagedClients
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.DomainResult
import org.evoionosp.abstrak.domain.server.AskedByUser
import org.evoionosp.abstrak.domain.server.ServerReachability
import org.evoionosp.abstrak.domain.session.SessionOwnership
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LibraryRepositoryImplTest {
    @get:Rule
    val serverRule = MockWebServerRule()
    private val testDispatcher = StandardTestDispatcher()
    private val connectivity = FakeConnectivityObserver()
    private lateinit var database: AbstrakDatabase
    private lateinit var repository: LibraryRepositoryImpl

    private var outOfReach = false

    @Before
    fun setUp() {
        database = TestDatabase.create()
        repository =
            LibraryRepositoryImpl(
                database = database,
                libraryDao = database.libraryDao(),
                audiobookDao = database.audiobookDao(),
                syncStateDao = database.librarySyncStateDao(),
                serviceFactory = AudiobookshelfLibraryServiceFactory(testManagedClients()),
                connectivityObserver = connectivity,
                ioDispatcher = testDispatcher,
                sessionOwnership = SessionOwnership { true },
                serverReachability = ServerReachability { outOfReach },
            )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `refreshLibraries offline succeeds from cache and fails without`() =
        runTest(testDispatcher) {
            connectivity.setConnected(false)
            assertEquals(
                DomainResult.Failure(CatalogError.CONNECTIVITY_UNAVAILABLE),
                repository.refreshLibraries(serverRule.baseUrl(), "token"),
            )
            database.libraryDao().upsertLibraries(listOf(library("lib1", isSelected = true)))
            assertEquals(
                DomainResult.Success(Unit),
                repository.refreshLibraries(serverRule.baseUrl(), "token"),
            )
        }

    @Test
    fun `refreshLibraries keeps only audiobook libraries and selects the first`() =
        runTest(testDispatcher) {
            serverRule.enqueueJson(
                200,
                """{"libraries": [
                    {"id": "lib1", "name": "Audiobooks", "displayOrder": 1, "mediaType": "book"},
                    {"id": "lib2", "name": "Pods", "displayOrder": 2, "mediaType": "podcast"}
                ]}""",
            )
            assertEquals(
                DomainResult.Success(Unit),
                repository.refreshLibraries(serverRule.baseUrl(), "token"),
            )
            assertEquals(listOf("lib1"), database.libraryDao().getLibraries().map { it.id })
            assertEquals("lib1", database.libraryDao().getSelectedLibrary()?.id)
        }

    @Test
    fun `refreshes of the library list asked for together make one request`() =
        runTest(testDispatcher) {
            serverRule.enqueueJson(200, """{"libraries": [{"id": "lib1", "name": "Audiobooks", "displayOrder": 1, "mediaType": "book"}]}""")
            val refreshes = List(3) { async { repository.refreshLibraries(serverRule.baseUrl(), "token") } }
            refreshes.forEach { assertEquals(DomainResult.Success(Unit), it.await()) }
            assertEquals(1, serverRule.server.requestCount)
        }

    @Test
    fun `a refresh the user waits on while the server is out of reach sends its own, rather than wait for one on its way`() =
        runTest(testDispatcher) {
            outOfReach = true
            val libraries = """{"libraries": [{"id": "lib1", "name": "Audiobooks", "displayOrder": 1, "mediaType": "book"}]}"""
            serverRule.server.enqueue(MockResponse().setHeadersDelay(500L, TimeUnit.MILLISECONDS).setBody(libraries))
            serverRule.enqueueJson(200, libraries)
            val background = async { repository.refreshLibraries(serverRule.baseUrl(), "token") }
            runCurrent()
            val asked = AskedByUser.run { repository.refreshLibraries(serverRule.baseUrl(), "token") }
            assertEquals(DomainResult.Success(Unit), asked)
            assertEquals(DomainResult.Success(Unit), background.await())
            assertEquals(2, serverRule.server.requestCount)
        }

    @Test
    fun `libraries answered after the session ended aren't written`() =
        runTest(testDispatcher) {
            val signedOut =
                LibraryRepositoryImpl(
                    database = database,
                    libraryDao = database.libraryDao(),
                    audiobookDao = database.audiobookDao(),
                    syncStateDao = database.librarySyncStateDao(),
                    serviceFactory = AudiobookshelfLibraryServiceFactory(testManagedClients()),
                    connectivityObserver = connectivity,
                    ioDispatcher = testDispatcher,
                    sessionOwnership = SessionOwnership { false },
                    serverReachability = ServerReachability { false },
                )
            serverRule.enqueueJson(200, """{"libraries": [{"id": "lib1", "name": "Audiobooks", "displayOrder": 1, "mediaType": "book"}]}""")
            // nothing left to update: the previous account's libraries stay out of the emptied database
            assertEquals(DomainResult.Success(Unit), signedOut.refreshLibraries(serverRule.baseUrl(), "token"))
            assertTrue(database.libraryDao().getLibraries().isEmpty())
        }

    @Test
    fun `refreshLibraries preserves the previous selection and prunes stale data`() =
        runTest(testDispatcher) {
            database.libraryDao().upsertLibraries(
                listOf(library("lib1", isSelected = true), library("lib-old")),
            )
            database.audiobookDao().upsertAudiobooks(listOf(book("gone", "lib-old")))
            database.librarySyncStateDao().upsert(
                LibrarySyncStateEntity("lib-old", "SUCCESS", 1L, null),
            )
            serverRule.enqueueJson(
                200,
                """{"libraries": [
                    {"id": "lib1", "name": "Audiobooks", "displayOrder": 1, "mediaType": "book"},
                    {"id": "lib3", "name": "More Books", "displayOrder": 2, "mediaType": "book"}
                ]}""",
            )
            assertEquals(
                DomainResult.Success(Unit),
                repository.refreshLibraries(serverRule.baseUrl(), "token"),
            )
            assertEquals(listOf("lib1", "lib3"), database.libraryDao().getLibraries().map { it.id })
            assertEquals("lib1", database.libraryDao().getSelectedLibrary()?.id)
            assertEquals(0, database.audiobookDao().countByLibraryId("lib-old"))
            assertNull(database.librarySyncStateDao().getSyncState("lib-old"))
        }

    @Test
    fun `refreshLibraries reports no audiobook libraries and wipes catalog`() =
        runTest(testDispatcher) {
            database.libraryDao().upsertLibraries(listOf(library("lib1", isSelected = true)))
            serverRule.enqueueJson(
                200,
                """{"libraries": [
                    {"id": "lib2", "name": "Pods", "displayOrder": 1, "mediaType": "podcast"}
                ]}""",
            )
            assertEquals(
                DomainResult.Failure(CatalogError.NO_AUDIOBOOK_LIBRARIES),
                repository.refreshLibraries(serverRule.baseUrl(), "token"),
            )
            assertEquals(0, database.libraryDao().countLibraries())
        }

    @Test
    fun `refreshLibraries reports auth errors even with a cache, and other errors only without one`() =
        runTest(testDispatcher) {
            serverRule.enqueueJson(401, "{}")
            assertEquals(
                DomainResult.Failure(CatalogError.AUTH),
                repository.refreshLibraries(serverRule.baseUrl(), "stale"),
            )
            database.libraryDao().upsertLibraries(listOf(library("lib1", isSelected = true)))
            serverRule.enqueueJson(401, "{}")
            assertEquals(
                DomainResult.Failure(CatalogError.AUTH),
                repository.refreshLibraries(serverRule.baseUrl(), "stale"),
            )
            serverRule.enqueueJson(500, "{}")
            assertEquals(
                DomainResult.Success(Unit),
                repository.refreshLibraries(serverRule.baseUrl(), "stale"),
            )
        }

    @Test
    fun `refreshLibraries reports a server it can't reach, with libraries on the device too, and keeps them`() =
        runTest(testDispatcher) {
            val deadUrl = DEAD_URL
            serverRule.server.shutdown()
            assertEquals(
                DomainResult.Failure(CatalogError.NETWORK),
                repository.refreshLibraries(deadUrl, "token"),
            )
            database.libraryDao().upsertLibraries(listOf(library("lib1", isSelected = true)))
            assertEquals(
                DomainResult.Failure(CatalogError.NETWORK),
                repository.refreshLibraries(deadUrl, "token"),
            )
            assertEquals(listOf("lib1"), database.libraryDao().getLibraries().map { it.id })
        }

    @Test
    fun `observeLibraries emits mapped entities`() =
        runTest(testDispatcher) {
            database.libraryDao().upsertLibraries(listOf(library("lib1", isSelected = true)))
            assertEquals(listOf("lib1"), repository.observeLibraries().first().map { it.id })
        }

    @Test
    fun `observeSelectedLibrary emits the selection`() =
        runTest(testDispatcher) {
            assertNull(repository.observeSelectedLibrary().first())
            database.libraryDao().upsertLibraries(listOf(library("lib1", isSelected = true)))
            assertEquals("lib1", repository.observeSelectedLibrary().first()?.id)
        }

    @Test
    fun `refreshLibraries maps unexpected http errors`() =
        runTest(testDispatcher) {
            serverRule.enqueueJson(500, "{}")
            assertEquals(
                DomainResult.Failure(CatalogError.UNKNOWN),
                repository.refreshLibraries(serverRule.baseUrl(), "token"),
            )
        }

    @Test
    fun `refreshLibraries maps invalid base urls`() =
        runTest(testDispatcher) {
            assertEquals(
                DomainResult.Failure(CatalogError.UNKNOWN),
                repository.refreshLibraries("", "token"),
            )
        }

    @Test
    fun `refreshLibraries maps unexpected failures`() =
        runTest(testDispatcher) {
            val failingFactory = mockk<AudiobookshelfLibraryServiceFactory>()
            every { failingFactory.create(any()) } throws IllegalStateException("boom")
            val failingRepository =
                LibraryRepositoryImpl(
                    database = database,
                    libraryDao = database.libraryDao(),
                    audiobookDao = database.audiobookDao(),
                    syncStateDao = database.librarySyncStateDao(),
                    serviceFactory = failingFactory,
                    connectivityObserver = connectivity,
                    ioDispatcher = testDispatcher,
                    sessionOwnership = SessionOwnership { true },
                    serverReachability = ServerReachability { false },
                )
            assertEquals(
                DomainResult.Failure(CatalogError.UNKNOWN),
                failingRepository.refreshLibraries(serverRule.baseUrl(), "token"),
            )
        }

    @Test
    fun `selectLibrary rejects unknown ids and flips selection`() =
        runTest(testDispatcher) {
            database.libraryDao().upsertLibraries(
                listOf(library("lib1", isSelected = true), library("lib2")),
            )
            assertEquals(
                DomainResult.Failure(CatalogError.NOT_FOUND),
                repository.selectLibrary("nope"),
            )
            assertEquals(
                DomainResult.Success(Unit),
                repository.selectLibrary("lib2"),
            )
            assertEquals("lib2", database.libraryDao().getSelectedLibrary()?.id)
        }

    private fun library(
        id: String,
        isSelected: Boolean = false,
    ): LibraryEntity =
        LibraryEntity(
            id = id,
            name = id,
            displayOrder = 1,
            isSelected = isSelected,
        )

    private fun book(
        id: String,
        libraryId: String,
    ): AudiobookEntity =
        AudiobookEntity(
            id = id,
            libraryId = libraryId,
            title = id,
            author = "Author",
            coverUrl = "https://host/cover",
            series = null,
            durationInSeconds = 10L,
        )
}
