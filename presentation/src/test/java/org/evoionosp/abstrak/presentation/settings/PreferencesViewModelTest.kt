package org.evoionosp.abstrak.presentation.settings
import app.cash.turbine.test
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.evoionosp.abstrak.domain.settings.AppSettings
import org.evoionosp.abstrak.domain.testing.FakeAppSettingsStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PreferencesViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `search preference shows the stored value and toggling saves it`() =
        runTest {
            val settings = FakeAppSettingsStore(AppSettings(searchAllLibraries = false))
            val viewModel = PreferencesViewModel(settings)
            viewModel.searchAllLibraries.test {
                assertNull(awaitItem())
                assertEquals(false, awaitItem())
                viewModel.onSearchAllLibrariesChange(true)
                assertEquals(true, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
            assertTrue(settings.settings.first().searchAllLibraries)
        }
}
