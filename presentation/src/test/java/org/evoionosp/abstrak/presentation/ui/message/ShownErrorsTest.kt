package org.evoionosp.abstrak.presentation.ui.message
import android.util.Log
import org.evoionosp.abstrak.presentation.testing.CapturingTree
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import timber.log.Timber

class ShownErrorsTest {
    private val logged = CapturingTree()
    private var nowMillis = 0L

    @Before
    fun setUp() {
        ShownErrors.forgetAll()
        ShownErrors.nowMillis = { nowMillis }
        Timber.plant(logged)
    }

    @After
    fun tearDown() {
        Timber.uproot(logged)
        ShownErrors.nowMillis = { System.nanoTime() / 1_000_000 }
        ShownErrors.forgetAll()
    }

    @Test
    fun `an error the user is shown leaves an info breadcrumb naming it and where`() {
        ShownErrors.error("NETWORK", "Library refresh")
        ShownErrors.warning("SESSION_EXPIRED", "Library refresh")
        assertEquals(
            listOf(
                CapturingTree.Entry(Log.INFO, "Showed error NETWORK on Library refresh", null),
                CapturingTree.Entry(Log.INFO, "Showed warning SESSION_EXPIRED on Library refresh", null),
            ),
            logged.entries,
        )
    }

    @Test
    fun `the same error shown again within ten seconds leaves no second breadcrumb`() {
        ShownErrors.error("NETWORK", "Library refresh")
        nowMillis = 9_999L
        ShownErrors.error("NETWORK", "Library refresh")
        ShownErrors.error("NETWORK", "Book Details")
        ShownErrors.error("SERVER", "Library refresh")
        nowMillis = 10_000L
        ShownErrors.error("NETWORK", "Library refresh")
        assertEquals(
            listOf(
                "Showed error NETWORK on Library refresh",
                "Showed error NETWORK on Book Details",
                "Showed error SERVER on Library refresh",
                "Showed error NETWORK on Library refresh",
            ),
            logged.entries.map { it.message },
        )
    }
}
