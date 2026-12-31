package org.evoionosp.abstrak.domain.library.usecase
import app.cash.turbine.test
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.domain.catalog.model.LibraryView
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.DomainResult
import org.evoionosp.abstrak.domain.settings.AppSettings
import org.evoionosp.abstrak.domain.testing.FakeAppSettingsStore
import org.evoionosp.abstrak.domain.testing.FakeLibraryRepository
import org.evoionosp.abstrak.domain.testing.testLibrary
import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryUseCasesTest {
    @Test
    fun `the selected library is the repository's`() =
        runTest {
            val selected = testLibrary(isSelected = true)
            val repository =
                FakeLibraryRepository(
                    libraries = listOf(selected, testLibrary(id = "lib-2")),
                    selectedLibrary = selected,
                )
            ObserveSelectedLibraryUseCase(repository)().test {
                assertEquals(selected, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `select library updates the selection, and shows the finished books again`() =
        runTest {
            val repository =
                FakeLibraryRepository(
                    libraries = listOf(testLibrary(isSelected = true), testLibrary(id = "lib-2")),
                    selectedLibrary = testLibrary(isSelected = true),
                )
            val view = LibraryView(asList = true, finishedHiddenIn = "lib-1", groupBySeries = true)
            val settings = FakeAppSettingsStore(AppSettings(libraryView = view))
            val result = SelectLibraryUseCase(repository, settings)("lib-2")
            assertEquals(DomainResult.Success(Unit), result)
            assertEquals("lib-2", repository.selectedLibraryFlow.value?.id)
            assertEquals(view.copy(finishedHiddenIn = null), settings.state.value.libraryView)
        }

    @Test
    fun `select library passes an override failure through`() =
        runTest {
            val repository =
                FakeLibraryRepository(
                    libraries = listOf(testLibrary(isSelected = true)),
                    selectedLibrary = testLibrary(isSelected = true),
                    selectResultOverride = DomainResult.Failure(CatalogError.AUTH),
                )
            val settings = FakeAppSettingsStore(AppSettings(libraryView = LibraryView(finishedHiddenIn = "lib-1")))
            assertEquals(
                DomainResult.Failure(CatalogError.AUTH),
                SelectLibraryUseCase(repository, settings)("lib-1"),
            )
            assertEquals("lib-1", settings.state.value.libraryView.finishedHiddenIn)
        }
}
