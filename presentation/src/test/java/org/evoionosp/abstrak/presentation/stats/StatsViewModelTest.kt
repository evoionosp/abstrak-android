package org.evoionosp.abstrak.presentation.stats

import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.testing.FakeListeningStatsRepository
import org.evoionosp.abstrak.domain.testing.FakeSessionStore
import org.evoionosp.abstrak.domain.testing.testListeningHistory
import org.evoionosp.abstrak.domain.testing.testRefreshListeningStatsUseCase
import org.evoionosp.abstrak.presentation.ui.stats.ListeningSnapshot
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class StatsViewModelTest {
    private val unconfined = UnconfinedTestDispatcher()
    private val appScope = CoroutineScope(SupervisorJob() + unconfined)
    private val sessions = FakeSessionStore(LoginSession("token", null, "user-1", "demo", "https://example.com"))
    private val repository = FakeListeningStatsRepository(testListeningHistory(TODAY to 84L, readAtMillis = NOW))
    private var nowMillis = NOW

    @Before
    fun setUp() {
        Dispatchers.setMain(unconfined)
    }

    @After
    fun tearDown() {
        appScope.cancel()
        Dispatchers.resetMain()
    }

    @Test
    fun `the first state is the device's copy, before anything else runs`() {
        val snapshot = ListeningSnapshot(repository, appScope)
        Dispatchers.setMain(StandardTestDispatcher())
        assertEquals(repository.history.value, viewModel(snapshot).history.value)
    }

    @Test
    fun `opening the page reads the stats anew, and shows what the server says now`() {
        val now = testListeningHistory(TODAY to 90L, readAtMillis = NOW + 1)
        repository.onRefresh = { repository.history.value = now }
        val viewModel = viewModel()
        assertEquals(1, repository.refreshes.size)
        assertEquals(now, viewModel.history.value)
    }

    @Test
    fun `with nothing on the device, the page has none until the server answers`() {
        val answer = repository.history.value
        repository.history.value = null
        val viewModel = viewModel()
        assertNull(viewModel.history.value)
        repository.history.value = answer
        assertEquals(answer, viewModel.history.value)
    }

    @Test
    fun `back in the app, only an old copy is read again`() {
        val viewModel = viewModel()
        viewModel.onForeground()
        assertEquals(1, repository.refreshes.size)
        nowMillis = NOW + 3_600_000L
        viewModel.onForeground()
        assertEquals(2, repository.refreshes.size)
    }

    private fun viewModel(snapshot: ListeningSnapshot = ListeningSnapshot(repository, appScope)) =
        StatsViewModel(snapshot, testRefreshListeningStatsUseCase(sessions, repository) { nowMillis })

    private companion object {
        val TODAY: LocalDate = LocalDate.of(2026, 12, 29)
        const val NOW = 1_700_000_000_000L
    }
}
