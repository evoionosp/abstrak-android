package org.evoionosp.abstrak.data.stats

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.data.stats.local.ListeningStatsStore
import org.evoionosp.abstrak.data.stats.local.StoredListening
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ListeningStatsStoreTest {
    @get:Rule
    val files = TemporaryFolder()

    private val listening =
        StoredListening(
            daysListened = 243,
            totalSeconds = 1_094_400L,
            secondsByDay = mapOf(LocalDate.of(2026, 12, 29) to 5_040L, LocalDate.of(1969, 12, 31) to 60L),
            readAtMillis = 1_700_000_000_000L,
        )

    @Test
    fun `there's none until the server has answered, and none again once it's forgotten`() =
        runTest {
            val store = store()
            assertNull(store.listening.first())
            store.put(listening)
            assertEquals(listening, store.listening.first())
            store.clear()
            assertNull(store.listening.first())
        }

    @Test
    fun `an answer replaces the one before it, no listening included`() =
        runTest {
            val store = store()
            store.put(listening)
            val none = StoredListening(daysListened = 0, totalSeconds = 0L, secondsByDay = emptyMap(), readAtMillis = 1L)
            store.put(none)
            assertEquals(none, store.listening.first())
        }

    private fun TestScope.store() =
        ListeningStatsStore(
            PreferenceDataStoreFactory.create(scope = backgroundScope) { files.root.resolve("listening.preferences_pb") },
        )
}
