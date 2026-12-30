package org.evoionosp.abstrak.diagnostics
import android.util.Log
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.domain.testing.FakeAppSettingsStore
import org.evoionosp.abstrak.domain.testing.FakeConnectivityObserver
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import timber.log.Timber

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class AppStateLogTest {
    private val messages = mutableListOf<String>()
    private val tree =
        object : Timber.Tree() {
            override fun log(
                priority: Int,
                tag: String?,
                message: String,
                t: Throwable?,
            ) {
                if (priority == Log.INFO) messages += message
            }
        }
    private val process =
        object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry.createUnsafe(this)
        }

    @Before
    fun plant() {
        Timber.plant(tree)
    }

    @After
    fun uproot() {
        Timber.uproot(tree)
    }

    private fun TestScope.start(
        network: FakeConnectivityObserver,
        settings: FakeAppSettingsStore,
    ) {
        AppStateLog(network, settings, backgroundScope).start(process.lifecycle)
    }

    @Test
    fun `the app's state leaves breadcrumbs when it starts and each time it changes`() =
        runTest(UnconfinedTestDispatcher()) {
            val network = FakeConnectivityObserver(initiallyConnected = true)
            val settings = FakeAppSettingsStore()
            start(network, settings)
            process.lifecycle.handleLifecycleEvent(Lifecycle.Event.ON_START)
            network.setConnected(false)
            network.setConnected(false)
            settings.setOfflineMode(true)
            process.lifecycle.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
            network.setConnected(true)
            assertEquals(
                listOf(
                    "Network online",
                    "Offline mode off",
                    "App in the foreground",
                    "Network offline",
                    "Offline mode on",
                    "App in the background",
                    "Network online",
                ),
                messages,
            )
        }
}
