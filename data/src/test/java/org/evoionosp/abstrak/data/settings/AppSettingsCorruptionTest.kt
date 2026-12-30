package org.evoionosp.abstrak.data.settings
import android.util.Log
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.evoionosp.abstrak.data.test.CapturingTree
import org.evoionosp.abstrak.domain.settings.AppSettings
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import timber.log.Timber

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppSettingsCorruptionTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @After
    fun tearDown() {
        scope.cancel()
    }

    /** A settings file cut short: its first map entry promises five bytes and holds one. */
    private fun storeOverCorruptFile(): AppSettingsDataStore {
        val file = folder.newFile("app_settings.preferences_pb").apply { writeBytes(byteArrayOf(0x0A, 0x05, 0x01)) }
        return AppSettingsDataStore(
            PreferenceDataStoreFactory.create(corruptionHandler = resetCorruptSettings(), scope = scope) { file },
        )
    }

    @Test
    fun `a corrupt settings file starts over from the defaults, and changes save again`() =
        runBlocking {
            val store = storeOverCorruptFile()
            assertEquals(AppSettings(), store.settings.first())
            store.setOfflineMode(true)
            assertTrue(store.settings.first().useOfflineMode)
        }

    @Test
    fun `a corrupt settings file is logged once, by its exception's class`() =
        runBlocking {
            val logged = CapturingTree().also(Timber::plant)
            try {
                val store = storeOverCorruptFile()
                store.settings.first()
                store.setOfflineMode(true)
                val warning = logged.entries.single()
                assertEquals(Log.WARN, warning.priority)
                assertTrue(warning.message.startsWith("The app settings file can't be read (CorruptionException"))
            } finally {
                Timber.uproot(logged)
            }
        }
}
